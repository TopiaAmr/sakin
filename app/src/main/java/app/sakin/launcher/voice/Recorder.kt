package app.sakin.launcher.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The microphone can't be used right now; [message] is fit to show the owner. */
class MicBusyException(message: String) : Exception(message)

/**
 * Records 16 kHz mono 16-bit PCM from the microphone into `filesDir/recordings/<timestamp>.wav` (max 60 s).
 * One Recorder = one Recording. Needs the RECORD_AUDIO permission to have been granted.
 */
class Recorder(private val context: Context) {

    /** A finished Recording. [path] is relative to filesDir (what Items store). */
    class Recorded(val file: File, val path: String, val durationMs: Long)

    /** 0..1, smoothed loudness of the latest audio, for the level meter. */
    @Volatile var level = 0f
        private set
    @Volatile var elapsedMs = 0L
        private set

    private val stop = AtomicBoolean(false)
    private val discard = AtomicBoolean(false)
    private val result = CompletableDeferred<Recorded?>()

    /** Starts recording. [onLimit] is called (on a background thread) when the 60 s limit ends it. Throws if the mic can't open. */
    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope, onLimit: () -> Unit) {
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio != null && audio.mode == AudioManager.MODE_IN_CALL) throw MicBusyException("Can't record during a call.")
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val file = File(dir, "${System.currentTimeMillis()}.wav")
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuf > 0) { "No microphone" }
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            max(minBuf, RATE / 5 * 2) // at least 200 ms
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); error("Microphone unavailable") }
        try { rec.startRecording() } catch (t: Throwable) { rec.release(); throw t }
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            rec.release(); throw MicBusyException("The microphone is in use by another app.")
        }
        // ATOMIC: even if the scope is cancelled right now, the body runs and releases the AudioRecord.
        scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
            var samples = 0L
            var peak = 0
            var hitLimit = false
            try {
                RandomAccessFile(file, "rw").use { out ->
                    out.write(ByteArray(HEADER)) // patched at the end
                    val buf = ShortArray(RATE / 20) // 50 ms
                    val bytes = ByteArray(buf.size * 2)
                    while (!stop.get() && isActive) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n <= 0) break
                        var sum = 0.0
                        for (i in 0 until n) {
                            val v = buf[i].toInt()
                            sum += v.toDouble() * v
                            peak = max(peak, abs(v))
                            bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte()
                        }
                        out.write(bytes, 0, n * 2)
                        samples += n
                        elapsedMs = samples * 1000 / RATE
                        val rms = sqrt(sum / n).toFloat()
                        level = max(min(1f, rms / 5000f), level * 0.7f)
                        if (samples >= MAX_SECONDS * RATE) { hitLimit = true; break }
                    }
                    writeHeader(out, samples * 2)
                }
            } catch (_: Throwable) {
                discard.set(true)
            } finally {
                runCatching { rec.stop() }
                rec.release()
                level = 0f
            }
            val durationMs = samples * 1000 / RATE
            // Too short or silent (mic blocked, muted) counts as empty audio.
            if (discard.get() || durationMs < MIN_MS || peak < MIN_PEAK) {
                file.delete()
                result.complete(null)
            } else result.complete(Recorded(file, "$DIR/${file.name}", durationMs))
            if (hitLimit && !discard.get()) onLimit()
        }
    }

    /** Ends the Recording and returns it, or null if it was empty (or cancelled). */
    suspend fun stop(): Recorded? {
        stop.set(true)
        return result.await()
    }

    /** Ends the Recording and deletes the file. */
    fun cancel() {
        discard.set(true); stop.set(true)
    }

    private fun writeHeader(f: RandomAccessFile, dataLen: Long) {
        fun le(v: Long, n: Int) = ByteArray(n) { ((v shr (8 * it)) and 0xFF).toByte() }
        f.seek(0)
        f.write("RIFF".toByteArray()); f.write(le(36 + dataLen, 4)); f.write("WAVEfmt ".toByteArray())
        f.write(le(16, 4)); f.write(le(1, 2)); f.write(le(1, 2)); f.write(le(RATE.toLong(), 4))
        f.write(le(RATE * 2L, 4)); f.write(le(2, 2)); f.write(le(16, 2))
        f.write("data".toByteArray()); f.write(le(dataLen, 4))
    }

    companion object {
        const val RATE = 16_000
        const val MAX_SECONDS = 60
        const val DIR = "recordings"
        private const val HEADER = 44
        private const val MIN_MS = 500L
        private const val MIN_PEAK = 250

        /** Resolves an Item's recordingPath (absolute, or relative to filesDir) to a file, or null if it's gone. */
        fun resolve(context: Context, path: String?): File? {
            if (path == null) return null
            val f = File(path).let { if (it.isAbsolute) it else File(context.filesDir, path) }
            return f.takeIf { it.isFile && it.length() > HEADER }
        }
    }
}
