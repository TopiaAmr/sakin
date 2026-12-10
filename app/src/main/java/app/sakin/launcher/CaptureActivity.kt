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
import app.sakin.launcher.ui.SaveConfirm
import app.sakin.launcher.ui.Sakin
import app.sakin.launcher.ui.Type
import app.sakin.launcher.ui.rememberSaveWithPermission
import kotlinx.coroutines.launch

/**
 * The Capture pop-up: a small bottom card over whatever app is open (like [QuickCategorizeActivity]).
 * Opened by the "Capture" Quick Settings tile. Text only for now; Stage B1 adds the mic.
 */
class CaptureActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        normalizeTileIntent(intent)
        // B1: when true, start a Voice capture as soon as the pop-up is up. Ignored until then.
        @Suppress("UNUSED_VARIABLE")
        val startVoice = intent.getBooleanExtra(EXTRA_START_VOICE, false)

        setContent {
            SakinTheme {
                Box(
                    Modifier.fillMaxSize().background(Color(0x99000000))
                        .clickable(remember { MutableInteractionSource() }, null) { finish() }
                        .imePadding().navigationBarsPadding().padding(16.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    CaptureSheet(
                        onSave = { item ->
                            // Finish only once the Item is stored, or the scope dies with the activity.
                            lifecycleScope.launch {
                                ItemStore.get(this@CaptureActivity).add(item)
                                Toast.makeText(this@CaptureActivity, "Saved to Inbox", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        },
                        onAskClaude = { text -> askClaude(text) },
                        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) {},
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        normalizeTileIntent(intent)
        setIntent(intent)
    }

    /** Long-pressing the tile makes Android open this activity with QS_TILE_PREFERENCES; treat that as start_voice. */
    private fun normalizeTileIntent(i: Intent) {
        if (i.action == TileService.ACTION_QS_TILE_PREFERENCES) i.putExtra(EXTRA_START_VOICE, true)
    }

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
         * Currently ignored; Stage B1 reads it in onCreate.
         */
        const val EXTRA_START_VOICE = "start_voice"

        fun intent(context: android.content.Context, startVoice: Boolean = false) =
            Intent(context, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_START_VOICE, startVoice)
    }
}

@Composable
private fun CaptureSheet(onSave: (NewItem) -> Unit, onAskClaude: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val saveWithPermission = rememberSaveWithPermission(onSave)
    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xFF151C1F))
            .border(1.dp, Sakin.glassStroke, RoundedCornerShape(28.dp)).padding(22.dp)
    ) {
        Text("CAPTURE", style = Type.label)
        Spacer(Modifier.height(10.dp))
        if (confirming && text.isNotBlank()) {
            SaveConfirm(text = text, onSave = saveWithPermission, onBack = { confirming = false })
        } else {
            Box(Modifier.fillMaxWidth().height(96.dp)) {
                if (text.isEmpty()) Text("Write a thought, or a Task with a time…", style = Type.body.copy(color = Sakin.inkFaint))
                BasicTextField(
                    text, { text = it }, textStyle = Type.body, cursorBrush = SolidColor(Sakin.claude),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxSize().focusRequester(focus)
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                // ── MIC SLOT (Stage B1): the 🎙 Voice capture button goes here, at the start of this row. ──
                Spacer(Modifier.weight(1f))
                Text(
                    "Ask Claude", style = Type.body.copy(color = Sakin.claude),
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = text.isNotBlank()) { onAskClaude(text) }
                        .alpha(if (text.isBlank()) 0.4f else 1f).padding(horizontal = 14.dp, vertical = 10.dp)
                )
                Spacer(Modifier.width(6.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(Sakin.claude)
                        .alpha(if (text.isBlank()) 0.4f else 1f)
                        .clickable(enabled = text.isNotBlank()) { keyboard?.hide(); confirming = true }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, null, tint = Sakin.ink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save", style = Type.body)
                }
            }
        }
    }
}
