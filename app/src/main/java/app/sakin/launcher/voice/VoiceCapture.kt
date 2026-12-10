package app.sakin.launcher.voice

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.sakin.launcher.expenses.GemmaEngine
import app.sakin.launcher.settings.SakinSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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
    /** [needsModel]: the Gemma model isn't on the phone, so the panel offers "Download the model in Settings →". */
    data class Failed(val message: String, val needsModel: Boolean = false) : VoiceState
}

/**
 * Drives one Voice capture at a time: permission, [Recorder], [VoiceToItems], preview. Create it with
 * [rememberVoiceCapture]; it lives in a ViewModel so a recreated Activity keeps the capture. All methods are
 * called from the main thread; the heavy work runs elsewhere.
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

    /** False when the preview must wait for Save (a capture started by the tile's long-press). */
    var autoSave by mutableStateOf(true)
        private set

    /** Bumped when the screen is left while previewing; the preview treats it like a touch (stops the countdown). */
    var leftTick by mutableIntStateOf(0)
        private set

    /** Set once the owner saved: from then on [cancel] must never delete the Recording. */
    private var committed = false

    private var recorder: Recorder? = null
    private var ticker: Job? = null
    private var work: Job? = null

    val isBusy get() = state !is VoiceState.Idle

    private fun hasPermission() =
        app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /**
     * Starts recording, asking for the microphone first if needed. [autoSave] = false makes the preview always
     * wait for Save.
     */
    fun begin(autoSave: Boolean = true) {
        if (state is VoiceState.Recording || state is VoiceState.Processing || state is VoiceState.Preview) return
        if (!SakinSettings.get(app).value.voiceCapture) return // Settings > Voice & AI > Voice capture is off
        this.autoSave = autoSave
        committed = false
        scope.launch {
            if (!gemma.hasModel()) {
                state = VoiceState.Failed(NO_MODEL, needsModel = true)
                return@launch
            }
            if (state is VoiceState.Recording || state is VoiceState.Processing || state is VoiceState.Preview) return@launch
            if (hasPermission()) startRecording()
            else { state = VoiceState.AskPermission(denied = false); launchPermission() }
        }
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
        } catch (e: MicBusyException) {
            state = VoiceState.Failed(e.message ?: MIC_BUSY)
            return
        } catch (_: Throwable) {
            state = VoiceState.Failed(MIC_BUSY)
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
                val items = withContext(Dispatchers.Default) {
                    VoiceToItems.convert(gemma, rec.file, rec.path,
                        onModelReady = { state = VoiceState.Processing("Writing it down…") })
                }
                ensureActive() // a Cancel that arrived meanwhile must not bring the preview back
                if (items.isEmpty()) { rec.file.delete(); state = VoiceState.Failed(EMPTY) }
                else state = VoiceState.Preview(items)
            } catch (c: CancellationException) {
                rec.file.delete(); throw c
            } catch (_: NoModelException) {
                rec.file.delete()
                state = VoiceState.Failed(NO_MODEL, needsModel = true)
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
        if (s is VoiceState.Preview && !committed) discardFiles(s)
        state = VoiceState.Idle
    }

    /** The owner saved (or the preview was auto-saved); the Recording stays for 7 days. Call before storing. */
    fun saved() { committed = true; state = VoiceState.Idle }

    /** The screen went to the background: a Recording stops being taken; a preview stops its auto-save countdown. */
    fun onStop() {
        when (state) {
            is VoiceState.Recording -> cancel()
            is VoiceState.Preview -> leftTick++
            else -> Unit
        }
    }

    /** The ViewModel is going away. */
    internal fun release() { if (state !is VoiceState.Idle) cancel() }

    /** The owner threw the preview away: delete its Recording. */
    fun discard() = cancel()

    private fun discardFiles(p: VoiceState.Preview) {
        p.items.mapNotNull { it.item.recordingPath }.distinct().forEach { Recorder.resolve(app, it)?.delete() }
    }

    private companion object {
        const val NO_MODEL = "Voice capture needs the Gemma model file on this phone. Typed Capture still works."
        const val MIC_BUSY = "The microphone isn't available right now. Try again in a moment."
        const val EMPTY = "I couldn't hear anything. Try again a little closer to the microphone."
    }
}

/** Holds the [VoiceCapture] across Activity recreation. */
class VoiceCaptureModel(app: Application) : AndroidViewModel(app) {
    val capture = VoiceCapture(app, viewModelScope)
    override fun onCleared() { capture.release() }
}

/** The [VoiceCapture] of this screen (kept by a ViewModel), with the microphone permission wired in. */
@Composable
fun rememberVoiceCapture(): VoiceCapture {
    val vc = viewModel<VoiceCaptureModel>().capture
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vc.onPermissionResult(it) }
    vc.launchPermission = { launcher.launch(Manifest.permission.RECORD_AUDIO) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vc.onStop() }
    return vc
}
