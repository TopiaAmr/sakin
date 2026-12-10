package app.sakin.launcher

import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.sakin.launcher.items.ItemStore
import app.sakin.launcher.items.NewItem
import app.sakin.launcher.ui.SakinTheme
import app.sakin.launcher.ui.SystemBarIcons
import app.sakin.launcher.ui.SaveConfirm
import app.sakin.launcher.ui.Sakin
import app.sakin.launcher.ui.Type
import app.sakin.launcher.ui.VoiceMicButton
import app.sakin.launcher.ui.VoicePanel
import app.sakin.launcher.ui.rememberSaveWithPermission
import app.sakin.launcher.voice.VoiceCapture
import app.sakin.launcher.voice.VoiceState
import app.sakin.launcher.voice.rememberVoiceCapture
import kotlinx.coroutines.launch

/**
 * The Capture pop-up: a small bottom card over whatever app is open (like [QuickCategorizeActivity]).
 * Opened by the "Capture" Quick Settings tile. Typed text, or a Voice capture with the mic button.
 */
class CaptureActivity : ComponentActivity() {

    /** Counts requests to start recording (tile long-press), so a second one while open starts it too. */
    private val voiceRequests = mutableIntStateOf(0)
    /** A capture started by the tile's long-press never auto-saves; the owner always taps Save. */
    private var voiceManual = false

    private fun requestVoice(i: Intent) {
        if (!app.sakin.launcher.settings.SakinSettings.get(this).value.voiceCapture) return // Voice capture is off in Settings
        voiceManual = i.action == TileService.ACTION_QS_TILE_PREFERENCES
        voiceRequests.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        normalizeTileIntent(intent)
        // When true (long-press on the tile), start a Voice capture as soon as the pop-up is up.
        // Only a fresh launch starts recording: a recreated Activity (savedInstanceState != null) must not restart it.
        if (savedInstanceState == null && wantsVoice(intent)) requestVoice(intent)

        setContent {
            SakinTheme {
                // A pop-up sits under a 60% black scrim over whatever app is behind it, so light icons read in both modes.
                SystemBarIcons(darkIcons = false)
                val voice = rememberVoiceCapture()
                // Long-press on the tile: begin recording at once (asks for the microphone first if needed).
                LaunchedEffect(voiceRequests.intValue) { if (voiceRequests.intValue > 0) voice.begin(autoSave = !voiceManual) }
                Box(
                    Modifier.fillMaxSize().background(Sakin.scrim)
                        // While a Voice capture is under way a stray tap outside must not throw it away.
                        .clickable(remember { MutableInteractionSource() }, null) { if (!voice.isBusy) finish() }
                        .imePadding().navigationBarsPadding().padding(16.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    CaptureSheet(
                        voice = voice,
                        onSaveAll = { items ->
                            voice.saved() // first: leaving the screen must not delete the Recording these Items point to
                            lifecycleScope.launch {
                                ItemStore.get(this@CaptureActivity).add(items)
                                Toast.makeText(this@CaptureActivity, if (items.size == 1) "Saved to Inbox" else "Saved ${items.size} Items to Inbox", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        },
                        onSave = { item ->
                            // Finish only once the Item is stored, or the scope dies with the activity.
                            lifecycleScope.launch {
                                ItemStore.get(this@CaptureActivity).add(item)
                                Toast.makeText(this@CaptureActivity, "Saved to Inbox", Toast.LENGTH_SHORT).show()
                                finishAfterPermissionPrompt(item)
                            }
                        },
                        onAskClaude = { text -> askClaude(text) },
                        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) {},
                    )
                }
            }
        }
    }

    private var finishOnResume = false
    private var pausedForPrompt = false

    /**
     * A timed Task makes the save flow ask for notification permission (a system dialog over this pop-up);
     * finishing right away would cut it off. So wait until the dialog has come and gone (we pause, then resume),
     * with a short fallback in case no dialog appears.
     */
    private fun finishAfterPermissionPrompt(item: NewItem) {
        val mayPrompt = item.kind == app.sakin.launcher.items.ItemKind.TASK && item.dueAt != null &&
            app.sakin.launcher.items.Reminders.needsNotificationPermission(this)
        if (!mayPrompt) { finish(); return }
        finishOnResume = true; pausedForPrompt = false
        window.decorView.postDelayed({ if (finishOnResume && !pausedForPrompt) finish() }, 1500)
    }

    override fun onPause() {
        super.onPause()
        if (finishOnResume) pausedForPrompt = true
    }

    override fun onResume() {
        super.onResume()
        if (finishOnResume && pausedForPrompt) finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        normalizeTileIntent(intent)
        setIntent(intent)
        if (wantsVoice(intent)) requestVoice(intent)
    }

    /** Long-pressing the tile makes Android open this activity with QS_TILE_PREFERENCES; treat that as start_voice. */
    private fun normalizeTileIntent(i: Intent) {
        if (i.action == TileService.ACTION_QS_TILE_PREFERENCES) i.putExtra(EXTRA_START_VOICE, true)
    }

    /**
     * This activity is exported, so `start_voice` from an arbitrary app must not start the microphone. It is honoured
     * only for the tile long-press action, or when the intent carries this process's private token (set by [intent]).
     */
    private fun wantsVoice(i: Intent): Boolean =
        i.getBooleanExtra(EXTRA_START_VOICE, false) &&
            (i.action == TileService.ACTION_QS_TILE_PREFERENCES || i.getStringExtra(EXTRA_TOKEN) == token)

    private fun askClaude(text: String) {
        val pkg = LauncherViewModel.claudePackages.firstOrNull { packageManager.getLaunchIntentForPackage(it) != null }
        if (pkg == null) { Toast.makeText(this, "Claude isn't installed", Toast.LENGTH_SHORT).show(); return }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(send) }
            .onSuccess { finish() }
            .onFailure { startActivity(packageManager.getLaunchIntentForPackage(pkg)); finish() }
    }

    companion object {
        /**
         * Boolean extra: open already recording. The tile's long-press arrives as this (see [normalizeTileIntent]).
         * Read in onCreate.
         */
        const val EXTRA_START_VOICE = "start_voice"

        private const val EXTRA_TOKEN = "voice_token"
        /** Unguessable per process; only Sakin's own code can build an intent that carries it. */
        private val token = java.util.UUID.randomUUID().toString()

        fun intent(context: android.content.Context, startVoice: Boolean = false) =
            Intent(context, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_START_VOICE, startVoice)
                .putExtra(EXTRA_TOKEN, token)
    }
}

@Composable
private fun CaptureSheet(voice: VoiceCapture, onSaveAll: (List<NewItem>) -> Unit, onSave: (NewItem) -> Unit, onAskClaude: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val saveWithPermission = rememberSaveWithPermission(onSave)
    // The keyboard comes up for typing, but not when a Voice capture is starting.
    LaunchedEffect(Unit) { if (!voice.isBusy) { focus.requestFocus(); keyboard?.show() } }
    LaunchedEffect(voice.isBusy) { if (voice.isBusy) keyboard?.hide() }

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Sakin.card)
            .border(1.dp, Sakin.glassStroke, RoundedCornerShape(28.dp)).padding(22.dp)
    ) {
        Text("CAPTURE", style = Type.label)
        Spacer(Modifier.height(10.dp))
        VoicePanel(voice, onSave = onSaveAll)
        if (voice.state is VoiceState.Idle || voice.state is VoiceState.Recording) {
        if (confirming && text.isNotBlank()) {
            SaveConfirm(text = text, onSave = saveWithPermission, onBack = { confirming = false })
        } else {
            Box(Modifier.fillMaxWidth().height(96.dp)) {
                if (text.isEmpty()) Text("Write a thought, or a Task with a time…", style = Type.body.copy(color = Sakin.inkFaint))
                BasicTextField(
                    text, { text = it }, textStyle = Type.body, cursorBrush = SolidColor(Sakin.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxSize().focusRequester(focus)
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                VoiceMicButton(voice, size = 44.dp)
                Spacer(Modifier.weight(1f))
                Text(
                    "Ask Claude", style = Type.body.copy(color = Sakin.accent),
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = text.isNotBlank()) { onAskClaude(text) }
                        .alpha(if (text.isBlank()) 0.4f else 1f).padding(horizontal = 14.dp, vertical = 10.dp)
                )
                Spacer(Modifier.width(6.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(Sakin.claudeButton)
                        .alpha(if (text.isBlank()) 0.4f else 1f)
                        .clickable(enabled = text.isNotBlank()) { keyboard?.hide(); confirming = true }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, null, tint = Sakin.onClaude, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save", style = Type.body.copy(color = Sakin.onClaude))
                }
            }
        }
        }
    }
}
