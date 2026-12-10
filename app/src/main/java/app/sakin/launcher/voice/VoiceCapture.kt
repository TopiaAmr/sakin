package app.sakin.launcher.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.sakin.launcher.expenses.GemmaEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where a Voice capture is. The UI ([app.sakin.launcher.ui.VoicePanel]) renders each one. */
sealed interface VoiceState {
    data object Idle : VoiceState
    /** The one-line reason is shown; [denied] = the system dialog was refused, so point to Settings. */
    data class AskPermission(val denied: Boolean) : VoiceState
    data object Recording : VoiceState
    /** "Listening…" while the model loads, then "Writing it down…" while it works. */
    data class Processing(val stage: String) : VoiceState
    data class Preview(val items: List<VoiceItem>) : VoiceState
    data class Failed(val message: String) : VoiceState
}

/**
 * Drives one Voice capture at a time: permission, [Recorder], [VoiceToItems], preview. Create it with
 * [rememberVoiceCapture]. All methods are called from the main thread; the heavy work runs elsewhere.
 */
class VoiceCapture(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val gemma = GemmaEngine(app)

    var state by mutableStateOf<VoiceState>(VoiceState.Idle)
        private set
    var elapsedMs by mutableLongStateOf(0L)
        private set
    var level by mutableFloatStateOf(0f)
        private set

    /** Set by [rememberVoiceCapture]: shows the system microphone dialog. */
    internal var launchPermission: () -> Unit = {}

    private var recorder: Recorder? = null
    private var ticker: Job? = null
    private var work: Job? = null

    val isBusy get() = state !is VoiceState.Idle

    private fun hasPermission() =
        app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Starts recording, asking for the microphone first if needed. */
    fun begin() {
        if (state is VoiceState.Recording || state is VoiceState.Processing || state is VoiceState.Preview) return
        if (!gemma.isAvailable()) {
            state = VoiceState.Failed("Voice capture needs the Gemma model file on this phone. Typed Capture still works.")
            return
        }
        if (hasPermission()) startRecording()
        else { state = VoiceState.AskPermission(denied = false); launchPermission() }
    }

    internal fun onPermissionResult(granted: Boolean) {
        if (granted) startRecording() else state = VoiceState.AskPermission(denied = true)
    }

    /** Asks for the system dialog again (from the "Allow microphone" button). */
    fun askPermissionAgain() = launchPermission()

    private fun startRecording() {
        val r = Recorder(app)
        try {
            r.start(scope) { scope.launch { finish() } } // the 60 s limit ends it like a tap on Stop
        } catch (_: Throwable) {
            state = VoiceState.Failed("The microphone isn't available right now. Try again in a moment.")
            return
        }
        recorder = r
        elapsedMs = 0; level = 0f
        state = VoiceState.Recording
        ticker = scope.launch {
            while (true) { elapsedMs = r.elapsedMs; level = r.level; delay(50) }
        }
    }

    /** Ends the Recording and turns it into Items. */
    fun finish() {
        val r = recorder ?: return
        recorder = null
        ticker?.cancel()
        state = VoiceState.Processing("Listening…")
        work = scope.launch {
            val rec = r.stop()
            if (rec == null) { state = VoiceState.Failed(EMPTY); return@launch }
            try {
                val items = VoiceToItems.convert(gemma, rec.file, rec.path,
                    onModelReady = { state = VoiceState.Processing("Writing it down…") })
                if (items.isEmpty()) { rec.file.delete(); state = VoiceState.Failed(EMPTY) }
                else state = VoiceState.Preview(items)
            } catch (c: CancellationException) {
                rec.file.delete(); throw c
            } catch (_: NoModelException) {
                rec.file.delete()
                state = VoiceState.Failed("Voice capture needs the Gemma model file on this phone. Typed Capture still works.")
            } catch (_: Throwable) {
                rec.file.delete()
                state = VoiceState.Failed("I couldn't turn that into Items. Please try again.")
            }
        }
    }

    /** Stops whatever is going on and throws the Recording away. */
    fun cancel() {
        recorder?.cancel(); recorder = null
        ticker?.cancel()
        work?.cancel()
        val s = state
        if (s is VoiceState.Preview) discardFiles(s)
        state = VoiceState.Idle
    }

    /** The owner saved (or the preview was auto-saved); the Recording stays for 7 days. */
    fun saved() { state = VoiceState.Idle }

    /** The owner threw the preview away: delete its Recording. */
    fun discard() = cancel()

    private fun discardFiles(p: VoiceState.Preview) {
        p.items.mapNotNull { it.item.recordingPath }.distinct().forEach { Recorder.resolve(app, it)?.delete() }
    }

    private companion object {
        const val EMPTY = "I couldn't hear anything. Try again a little closer to the microphone."
    }
}

/** Creates a [VoiceCapture] tied to the composition (cancelled when it leaves) with the microphone permission wired in. */
@Composable
fun rememberVoiceCapture(): VoiceCapture {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vc = remember { VoiceCapture(context, scope) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vc.onPermissionResult(it) }
    vc.launchPermission = { launcher.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(vc) { onDispose { vc.cancel() } }
    return vc
}
