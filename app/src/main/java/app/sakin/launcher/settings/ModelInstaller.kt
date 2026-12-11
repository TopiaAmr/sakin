package app.sakin.launcher.settings

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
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
 *
 * On Android 14+ the purpose-built API for a user-started transfer is a user-initiated data transfer job
 * (`JobInfo.Builder.setUserInitiated`); it is not used here because it would need its own job service and
 * WorkManager has no wrapper for it. dataSync foreground services have a time limit on Android 15; when it fires the worker
 * is stopped and rescheduled by WorkManager, and the download resumes from the `.part` file (see [ModelDownloadWorker]).
 */
class GemmaModel private constructor(private val app: Context) {

    // No file access here (this can be the main thread): the disk is read by refresh().
    private val _state = MutableStateFlow<ModelState>(ModelState.Checking)
    val state: StateFlow<ModelState> = _state.asStateFlow()

    fun dispatch(e: ModelEvent) { _state.update { ModelReducer.reduce(it, e) } }

    private fun phase(): WorkPhase = runCatching {
        val infos = WorkManager.getInstance(app).getWorkInfosForUniqueWork(WORK_NAME).get()
        when {
            infos.any { it.state == WorkInfo.State.RUNNING } -> WorkPhase.RUNNING
            infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } -> WorkPhase.QUEUED
            else -> WorkPhase.NONE
        }
    }.getOrDefault(WorkPhase.NONE)

    private fun freeBytes(): Long =
        runCatching { StatFs(app.getExternalFilesDir(null)!!.path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    /** Re-reads the disk and WorkManager (app start, Settings opened, back from the background). Off the main thread. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        val fresh = ModelReducer.initial(installedModel(app), partFile(app)?.length() ?: 0L, phase())
        _state.update { cur ->
            when {
                // A failure stays until it is dismissed (or, for lack of space, until there is enough) and nothing else is going on.
                cur is ModelState.Failed && (fresh is ModelState.NotInstalled || fresh is ModelState.Paused) ->
                    if (cur.needBytes > 0 && freeBytes() >= cur.needBytes) fresh else cur
                else -> fresh
            }
        }
    }

    /** Closes the failure message and shows what is really on disk. */
    suspend fun dismissError() {
        _state.update { if (it is ModelState.Failed) ModelState.NotInstalled else it }
        refresh()
    }

    /** True when the active network is mobile data (or otherwise metered): the owner is asked before 2.6 GB goes over it. */
    fun onMeteredNetwork(): Boolean = isMetered(app)

    /** Starts or resumes. Refuses, with a message in [state], when there is not enough room. */
    suspend fun start() {
        // A paused or cancelled worker may still be winding down; two writers on one file would corrupt it.
        awaitIdle()
        val dir = app.getExternalFilesDir(null)
        if (dir == null) { dispatch(ModelEvent.Start(0)); dispatch(ModelEvent.Error("This phone's storage isn't available.")); return }
        val have = File(dir, ModelSpec.PART_NAME).length()
        val need = ModelSpec.requiredFreeBytes(have)
        val free = freeBytes()
        if (free < need) {
            dispatch(ModelEvent.Start(have))
            dispatch(ModelEvent.Error("Not enough free space: needs ${Sizes.human(need)}, ${Sizes.human(free)} free.", needBytes = need))
            return
        }
        dispatch(ModelEvent.Start(have))
        prefs(app).edit().putBoolean(KEY_WARNED, false).putLong(KEY_LAST_OFFSET, have).putInt(KEY_STALLS, 0).apply()
        // Starting on mobile data means the owner just agreed to it; the worker only speaks up if the network turns metered later.
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(Data.Builder().putBoolean(ModelDownloadWorker.KEY_MOBILE_OK, isMetered(app)).build())
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** Stops the worker and keeps the bytes already downloaded. */
    fun pause() {
        dispatch(ModelEvent.Pause)
        WorkManager.getInstance(app).cancelUniqueWork(WORK_NAME)
    }

    /** Stops the worker, waits for it to let go of the file, and throws the partial file away. */
    suspend fun cancel() {
        dispatch(ModelEvent.Cancel)
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(WORK_NAME).await() }
        awaitIdle()
        withContext(Dispatchers.IO) { partFile(app)?.delete(); partEtagFile(app)?.delete() }
    }

    /** Polls until no worker is RUNNING (it holds the file until it has stopped), for at most about 15 s. */
    private suspend fun awaitIdle() = withContext(Dispatchers.IO) {
        repeat(75) {
            if (phase() != WorkPhase.RUNNING) return@withContext
            delay(200)
        }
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
        private const val PREFS = "model_download"
        internal const val KEY_WARNED = "mobile_warned"
        internal const val KEY_LAST_OFFSET = "last_offset"
        internal const val KEY_STALLS = "stalls"
        @Volatile private var instance: GemmaModel? = null

        fun get(context: Context): GemmaModel = instance ?: synchronized(this) {
            instance ?: GemmaModel(context.applicationContext).also { instance = it }
        }

        internal fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun isMetered(context: Context): Boolean =
            context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false

        fun isOnline(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

        /** The model file the engine would use, with its size; null when there is none. Lists a folder: not for the main thread. */
        fun installedModel(context: Context): Pair<String, Long>? =
            GemmaEngine(context).modelFile()?.let { it.name to it.length() }

        fun partFile(context: Context): File? = context.getExternalFilesDir(null)?.let { File(it, ModelSpec.PART_NAME) }

        /** Remembers the server's ETag for the partial file, so a resume can say `If-Range`. */
        fun partEtagFile(context: Context): File? = context.getExternalFilesDir(null)?.let { File(it, ModelSpec.PART_NAME + ".etag") }
    }
}

/** A failure that retrying cannot fix (the server said no, the file is not the one we expect). */
private class PermanentFailure(message: String) : IOException(message)

/**
 * Downloads [ModelSpec.URL] into the `.part` file, then checks the SHA-256 and renames it to `*.litertlm`.
 * Resumable: it asks for `Range: bytes=<size of .part>-` with `If-Range` set to the ETag it saw. A network error returns
 * `retry()` (WorkManager backs off and waits for a connection); giving up needs [ModelSpec.MAX_STALLS] attempts in a row that
 * made no progress. A stop by the owner (Pause) leaves the file for next time. If Android stops the worker (the foreground
 * service time limit, a lost network) the cancellation is reported as waiting and WorkManager reschedules it.
 */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val model = GemmaModel.get(context)
    private var lastNotified = 0L

    override suspend fun doWork(): Result = lock.withLock { run() } // one download at a time, whatever WorkManager does

    private suspend fun run(): Result {
        val dir = applicationContext.getExternalFilesDir(null) ?: return fail("This phone's storage isn't available.")
        val part = File(dir, ModelSpec.PART_NAME)
        if (part.length() > ModelSpec.SIZE) part.delete()
        withContext(Dispatchers.IO) { trimTail(part) }
        model.dispatch(ModelEvent.WorkerRunning(part.length()))
        // Android 12+ refuses a foreground service started from the background (after a restart); the download still runs.
        runCatching { setForeground(foregroundInfo(part.length())) }
        try {
            if (part.length() < ModelSpec.SIZE) {
                val free = StatFs(dir.path).availableBytes
                val need = ModelSpec.requiredFreeBytes(part.length())
                if (free < need) return fail("Not enough free space: needs ${Sizes.human(need)}, ${Sizes.human(free)} free.", need)
                download(part)
            }
            model.dispatch(ModelEvent.Downloaded)
            notify(foregroundInfo(ModelSpec.SIZE, verifying = true))
            val digest = withContext(Dispatchers.IO) {
                part.inputStream().buffered(1 shl 20).use { Checksum.sha256Hex(it) { ensureActive() } }
            }
            if (!Checksum.matches(digest)) {
                part.delete(); GemmaModel.partEtagFile(applicationContext)?.delete()
                return fail("The downloaded file is damaged (checksum mismatch) and was deleted. Try again.")
            }
            val target = File(dir, ModelSpec.FILE_NAME)
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) return fail("Couldn't move the model into place.")
            GemmaModel.partEtagFile(applicationContext)?.delete()
            model.dispatch(ModelEvent.Verified(target.name, target.length()))
            done()
            return Result.success()
        } catch (e: CancellationException) {
            // Pause (or the notification's Pause button): keep the file. Anything else (network lost, service time limit) is a wait.
            if (stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP) model.dispatch(ModelEvent.Pause)
            else model.dispatch(ModelEvent.Waiting(online = GemmaModel.isOnline(applicationContext)))
            throw e
        } catch (e: PermanentFailure) {
            return fail(e.message ?: "Download failed.")
        } catch (e: IOException) {
            // Only attempts that moved the file forward are forgiven: 10 in a row that did not give up.
            val prefs = GemmaModel.prefs(applicationContext)
            val now = part.length()
            val stalls = if (now > prefs.getLong(GemmaModel.KEY_LAST_OFFSET, 0L)) 0 else prefs.getInt(GemmaModel.KEY_STALLS, 0) + 1
            prefs.edit().putLong(GemmaModel.KEY_LAST_OFFSET, now).putInt(GemmaModel.KEY_STALLS, stalls).apply()
            if (stalls >= ModelSpec.MAX_STALLS) return fail("The download keeps failing (${e.message ?: "network error"}). Check the connection and try again.")
            model.dispatch(ModelEvent.Waiting(online = GemmaModel.isOnline(applicationContext)))
            return Result.retry()
        }
    }

    /** Cuts the end off a partial file before resuming: a tail that never reached the disk can't be trusted. */
    private fun trimTail(part: File) {
        val len = part.length()
        if (len <= 0) return
        RandomAccessFile(part, "rw").use { it.setLength((len - ModelSpec.RESUME_TRIM).coerceAtLeast(0)) }
        if (part.length() == 0L) GemmaModel.partEtagFile(applicationContext)?.delete()
    }

    private fun fail(message: String, needBytes: Long = 0): Result {
        model.dispatch(ModelEvent.Error(message, needBytes))
        return Result.failure()
    }

    /** Appends to [part] from the server, following redirects (Hugging Face hands the bytes to its CDN) over https only. */
    private suspend fun download(part: File) = withContext(Dispatchers.IO) {
        var offset = part.length()
        val etagFile = GemmaModel.partEtagFile(applicationContext)
        val savedEtag = if (offset > 0) etagFile?.takeIf { it.exists() }?.readText()?.trim() else null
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
                if (offset > 0) {
                    c.setRequestProperty("Range", "bytes=$offset-")
                    // If the file changed since, the server answers 200 with everything and we start again.
                    if (!savedEtag.isNullOrEmpty()) c.setRequestProperty("If-Range", savedEtag)
                }
                when (val code = c.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val next = URL(url, c.getHeaderField("Location") ?: throw PermanentFailure("Bad redirect."))
                        if (next.protocol != "https" || ++hops > 6) throw PermanentFailure("The server redirected somewhere unsafe.")
                        url = next
                        continue
                    }
                    200, 206 -> {
                        if (code == 206) {
                            // "bytes 100-999/1000": must continue exactly where the file ends.
                            val range = Regex("""bytes (\d+)-\d+/(\d+)""").find(c.getHeaderField("Content-Range").orEmpty())
                            val start = range?.groupValues?.get(1)?.toLongOrNull()
                            val total = range?.groupValues?.get(2)?.toLongOrNull()
                            if (start != offset || total != ModelSpec.SIZE) throw PermanentFailure("The server sent the wrong part of the file.")
                        } else {
                            if (c.contentLengthLong != ModelSpec.SIZE) throw PermanentFailure("The file on the server isn't the one Sakin expects.")
                            offset = 0 // the server ignored the Range (or the file changed): start over
                        }
                        c.getHeaderField("ETag")?.let { etagFile?.writeText(it) }
                        write(part, c.inputStream, offset)
                        return@withContext
                    }
                    416 -> { part.delete(); etagFile?.delete(); throw IOException("Resume point rejected; starting again.") }
                    else -> if (code in 400..499) throw PermanentFailure("The download server said no (HTTP $code).")
                        else throw IOException("Server error (HTTP $code).")
                }
            } finally { c.disconnect() }
        }
    }

    /**
     * Writes [input] into [part] starting at exactly [offset]. The file is never created by an append: if it is not exactly
     * [offset] bytes long (it was deleted or changed since we looked), this attempt stops and the next one looks again.
     */
    private suspend fun write(part: File, input: java.io.InputStream, offset: Long) {
        if (offset > 0 && (!part.exists() || part.length() != offset)) throw IOException("The partial file changed; checking again.")
        RandomAccessFile(part, "rw").use { raf ->
            if (offset == 0L) raf.setLength(0)
            raf.seek(offset)
            input.use { copy(it, raf, offset) }
        }
    }

    private suspend fun copy(input: java.io.InputStream, out: RandomAccessFile, start: Long) {
        val buf = ByteArray(256 * 1024)
        var written = start
        var lastProgress = 0L
        var lastMeterCheck = 0L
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
            if (now - lastMeterCheck >= 10_000) { lastMeterCheck = now; warnIfMobileData() }
        }
        if (written != ModelSpec.SIZE) throw IOException("The connection closed early.")
        model.dispatch(ModelEvent.Progress(written))
    }

    /** The owner agreed to the network they started on. If it has turned into mobile data since, say so once; never block. */
    private fun warnIfMobileData() {
        if (inputData.getBoolean(KEY_MOBILE_OK, false)) return
        val prefs = GemmaModel.prefs(applicationContext)
        if (prefs.getBoolean(GemmaModel.KEY_WARNED, false) || !GemmaModel.isMetered(applicationContext)) return
        prefs.edit().putBoolean(GemmaModel.KEY_WARNED, true).apply()
        val open = PendingIntent.getActivity(
            applicationContext, 2, MainActivity.settingsIntent(applicationContext, SettingsSection.VOICE_AI),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(applicationContext, channel())
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("Downloading over mobile data")
            .setContentText("Pause in Settings if you'd rather wait for Wi-Fi.")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { applicationContext.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 2, n) }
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

    companion object {
        const val KEY_MOBILE_OK = "mobile_ok"
        private const val CHANNEL = "model_download"
        private const val NOTIFICATION_ID = 4201
        /** Process-wide: only one worker may touch the `.part` file at a time (a Pause then Resume can overlap two). */
        private val lock = Mutex()
    }
}
