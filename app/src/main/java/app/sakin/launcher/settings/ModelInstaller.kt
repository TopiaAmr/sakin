package app.sakin.launcher.settings

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.StatFs
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import app.sakin.launcher.MainActivity
import app.sakin.launcher.R
import app.sakin.launcher.expenses.GemmaEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * The Gemma model on this phone: one process-wide [state] that Settings, Expenses and Voice capture read.
 *
 * Why WorkManager and not `DownloadManager`: the model is 2.6 GB and the owner must be able to Pause and Resume it,
 * and `DownloadManager` has no public pause or resume (only enqueue and remove). A WorkManager worker running as a
 * `dataSync` foreground service survives leaving Settings and the screen turning off, is rescheduled by Android after the
 * process dies or the phone restarts, waits for a network on its own, and resumes with an HTTP `Range` request from the
 * `.part` file, so Pause is just "stop the worker, keep the file". Nothing here needs a storage permission: the file lives
 * in the app's own external files folder, where the engine already looks.
 */
class GemmaModel private constructor(private val app: Context) {

    private val _state = MutableStateFlow(
        ModelReducer.initial(installedModel(app), partFile(app)?.length() ?: 0L, WorkPhase.NONE)
    )
    val state: StateFlow<ModelState> = _state.asStateFlow()

    fun dispatch(e: ModelEvent) { _state.update { ModelReducer.reduce(it, e) } }

    /** Re-reads the disk and WorkManager (app start, Settings opened, back from the background). Cheap. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        val work = runCatching {
            val infos = WorkManager.getInstance(app).getWorkInfosForUniqueWork(WORK_NAME).get()
            when {
                infos.any { it.state == WorkInfo.State.RUNNING } -> WorkPhase.RUNNING
                infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } -> WorkPhase.QUEUED
                else -> WorkPhase.NONE
            }
        }.getOrDefault(WorkPhase.NONE)
        val fresh = ModelReducer.initial(installedModel(app), partFile(app)?.length() ?: 0L, work)
        // A Failed message stays on screen until the owner acts; everything else follows the disk and the worker.
        _state.update { if (it is ModelState.Failed && fresh is ModelState.NotInstalled) it else fresh }
    }

    /** True when the active network is mobile data (or otherwise metered): the owner is asked before 2.6 GB goes over it. */
    fun onMeteredNetwork(): Boolean = app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false

    /** Starts or resumes. Refuses, with a message in [state], when there is not enough room. */
    fun start() {
        val dir = app.getExternalFilesDir(null)
        if (dir == null) { dispatch(ModelEvent.Start(0)); dispatch(ModelEvent.Error("This phone's storage isn't available.")); return }
        val part = File(dir, ModelSpec.PART_NAME)
        val have = part.length()
        val need = ModelSpec.requiredFreeBytes(have)
        val free = runCatching { StatFs(dir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (free < need) {
            dispatch(ModelEvent.Start(have))
            dispatch(ModelEvent.Error("Not enough free space: needs ${Sizes.human(need)}, ${Sizes.human(free)} free."))
            return
        }
        dispatch(ModelEvent.Start(have))
        enqueue()
    }

    private fun enqueue() {
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** Stops the worker and keeps the bytes already downloaded. */
    fun pause() {
        dispatch(ModelEvent.Pause)
        WorkManager.getInstance(app).cancelUniqueWork(WORK_NAME)
    }

    /** Stops the worker and throws the partial file away. */
    suspend fun cancel() {
        dispatch(ModelEvent.Cancel)
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(WORK_NAME).await() }
        withContext(Dispatchers.IO) { partFile(app)?.delete() }
    }

    /** Deletes the installed model (any `*.litertlm` the engine would use). */
    suspend fun delete() {
        withContext(Dispatchers.IO) {
            GemmaEngine(app).close()
            app.getExternalFilesDir(null)?.listFiles { f -> f.name.endsWith(".litertlm") }?.forEach { it.delete() }
        }
        dispatch(ModelEvent.Deleted)
    }

    companion object {
        const val WORK_NAME = "gemma_model_download"
        @Volatile private var instance: GemmaModel? = null

        fun get(context: Context): GemmaModel = instance ?: synchronized(this) {
            instance ?: GemmaModel(context.applicationContext).also { instance = it }
        }

        /** The model file the engine would use, with its size; null when there is none. */
        fun installedModel(context: Context): Pair<String, Long>? =
            GemmaEngine(context).modelFile()?.let { it.name to it.length() }

        fun partFile(context: Context): File? = context.getExternalFilesDir(null)?.let { File(it, ModelSpec.PART_NAME) }
    }
}

/** A failure that retrying cannot fix (the server said no, the file is not the one we expect). */
private class PermanentFailure(message: String) : IOException(message)

/**
 * Downloads [ModelSpec.URL] into the `.part` file, then checks the SHA-256 and renames it to `*.litertlm`.
 * Resumable: it asks for `Range: bytes=<size of .part>-`. A network error returns `retry()` (WorkManager backs off and
 * waits for a connection); a stop by the owner (Pause) leaves the file for next time.
 */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val model = GemmaModel.get(context)
    private var lastNotified = 0L

    override suspend fun doWork(): Result {
        val dir = applicationContext.getExternalFilesDir(null)
            ?: return fail("This phone's storage isn't available.")
        val part = File(dir, ModelSpec.PART_NAME)
        if (part.length() > ModelSpec.SIZE) part.delete()
        model.dispatch(ModelEvent.WorkerRunning(part.length()))
        // Android 12+ refuses a foreground service started from the background (after a restart); the download still runs.
        runCatching { setForeground(foregroundInfo(part.length())) }
        try {
            if (part.length() < ModelSpec.SIZE) {
                val free = StatFs(dir.path).availableBytes
                if (free < ModelSpec.requiredFreeBytes(part.length())) {
                    return fail("Not enough free space: needs ${Sizes.human(ModelSpec.requiredFreeBytes(part.length()))}, ${Sizes.human(free)} free.")
                }
                download(part)
            }
            model.dispatch(ModelEvent.Downloaded)
            notify(foregroundInfo(ModelSpec.SIZE, verifying = true))
            val digest = withContext(Dispatchers.IO) {
                part.inputStream().buffered(1 shl 20).use { Checksum.sha256Hex(it) { ensureActive() } }
            }
            if (!Checksum.matches(digest)) {
                part.delete()
                return fail("The downloaded file is damaged (checksum mismatch) and was deleted. Try again.")
            }
            val target = File(dir, ModelSpec.FILE_NAME)
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) return fail("Couldn't move the model into place.")
            model.dispatch(ModelEvent.Verified(target.name, target.length()))
            done()
            return Result.success()
        } catch (e: CancellationException) {
            // Pause (or the notification's Pause button): keep the file. Anything else (network lost) is a wait.
            if (stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP) model.dispatch(ModelEvent.Pause)
            else model.dispatch(ModelEvent.Waiting)
            throw e
        } catch (e: PermanentFailure) {
            return fail(e.message ?: "Download failed.")
        } catch (e: IOException) {
            if (runAttemptCount >= MAX_ATTEMPTS) return fail("The download keeps failing (${e.message ?: "network error"}). Check the connection and try again.")
            model.dispatch(ModelEvent.Waiting)
            return Result.retry()
        }
    }

    private fun fail(message: String): Result {
        model.dispatch(ModelEvent.Error(message))
        return Result.failure()
    }

    /** Appends to [part] from the server, following redirects (Hugging Face hands the bytes to its CDN) over https only. */
    private suspend fun download(part: File) = withContext(Dispatchers.IO) {
        var offset = part.length()
        var url = URL(ModelSpec.URL)
        var hops = 0
        while (true) {
            ensureActive()
            val c = url.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 20_000
                c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", "Sakin")
                c.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) c.setRequestProperty("Range", "bytes=$offset-")
                when (val code = c.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val next = URL(url, c.getHeaderField("Location") ?: throw PermanentFailure("Bad redirect."))
                        if (next.protocol != "https" || ++hops > 6) throw PermanentFailure("The server redirected somewhere unsafe.")
                        url = next
                        continue
                    }
                    200, 206 -> {
                        var append = code == 206
                        if (code == 206) {
                            // "bytes 100-999/1000": must continue exactly where the file ends.
                            val range = Regex("""bytes (\d+)-\d+/(\d+)""").find(c.getHeaderField("Content-Range").orEmpty())
                            val start = range?.groupValues?.get(1)?.toLongOrNull()
                            val total = range?.groupValues?.get(2)?.toLongOrNull()
                            if (start != offset || total != ModelSpec.SIZE) throw PermanentFailure("The server sent the wrong part of the file.")
                        } else {
                            if (c.contentLengthLong != ModelSpec.SIZE) throw PermanentFailure("The file on the server isn't the one Sakin expects.")
                            offset = 0 // the server ignored the Range: start over
                        }
                        part.parentFile?.mkdirs()
                        java.io.FileOutputStream(part, append).use { out ->
                            c.inputStream.use { input -> copy(input, out, offset) }
                        }
                        return@withContext
                    }
                    416 -> { part.delete(); throw IOException("Resume point rejected; starting again.") }
                    else -> if (code in 400..499) throw PermanentFailure("The download server said no (HTTP $code).")
                        else throw IOException("Server error (HTTP $code).")
                }
            } finally { c.disconnect() }
        }
    }

    private suspend fun copy(input: java.io.InputStream, out: java.io.OutputStream, start: Long) {
        val buf = ByteArray(256 * 1024)
        var written = start
        var lastProgress = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            written += n
            val now = System.currentTimeMillis()
            if (now - lastProgress >= 400) {
                lastProgress = now
                model.dispatch(ModelEvent.Progress(written))
                if (now - lastNotified >= 1_000) { lastNotified = now; runCatching { setForeground(foregroundInfo(written)) } }
            }
        }
        out.flush()
        if (written != ModelSpec.SIZE) throw IOException("The connection closed early.")
        model.dispatch(ModelEvent.Progress(written))
    }

    private fun channel(): String {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Model download", NotificationManager.IMPORTANCE_LOW))
        }
        return CHANNEL
    }

    private fun foregroundInfo(bytes: Long, verifying: Boolean = false): ForegroundInfo {
        val open = PendingIntent.getActivity(
            applicationContext, 0, MainActivity.settingsIntent(applicationContext, SettingsSection.VOICE_AI),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pct = Sizes.percent(bytes, ModelSpec.SIZE)
        val b = Notification.Builder(applicationContext, channel())
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(if (verifying) "Checking the Gemma model…" else "Downloading Gemma")
            .setContentText(if (verifying) "Almost done" else "$pct%  ·  ${Sizes.mb(bytes)} of ${Sizes.mb(ModelSpec.SIZE)}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setProgress(100, pct, verifying)
        if (!verifying) {
            b.addAction(Notification.Action.Builder(null, "Pause", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)).build())
        }
        return ForegroundInfo(NOTIFICATION_ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun notify(info: ForegroundInfo) { runCatching { applicationContext.getSystemService(NotificationManager::class.java).notify(info.notificationId, info.notification) } }

    private fun done() {
        val open = PendingIntent.getActivity(
            applicationContext, 1, MainActivity.settingsIntent(applicationContext, SettingsSection.VOICE_AI),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(applicationContext, channel())
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("Gemma is ready")
            .setContentText("Voice capture and Expenses can use it now.")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { applicationContext.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, n) }
    }

    private companion object {
        const val CHANNEL = "model_download"
        const val NOTIFICATION_ID = 4201
        const val MAX_ATTEMPTS = 10
    }
}
