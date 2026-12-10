package app.sakin.launcher.ui

import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import app.sakin.launcher.items.ItemStore
import app.sakin.launcher.items.NewItem
import app.sakin.launcher.voice.VoiceState
import app.sakin.launcher.voice.rememberVoiceCapture
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A small hand-drawn spark in Claude's colour (not the official logo). */
@Composable
fun ClaudeSpark(modifier: Modifier = Modifier) {
    val color = Sakin.accent
    Canvas(modifier.size(22.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2
        for (i in 0 until 10) {
            val a = i * (2 * PI / 10) + if (i % 2 == 0) 0.0 else 0.15
            val len = if (i % 2 == 0) r else r * 0.72f
            drawLine(
                color, c,
                Offset(c.x + (len * cos(a)).toFloat(), c.y + (len * sin(a)).toFloat()),
                strokeWidth = size.minDimension * 0.13f, cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun ClaudeCard(
    claude: AppEntry?,
    repo: AppRepository,
    modifier: Modifier = Modifier,
    /** Called with the Item to save when the owner confirms a Capture (Save button). */
    onSaveItem: (NewItem) -> Unit = {},
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    val voice = rememberVoiceCapture()
    val scope = rememberCoroutineScope()
    val saveWithPermission = rememberSaveWithPermission { item ->
        onSaveItem(item)
        text = ""; confirming = false; focus.clearFocus()
        Toast.makeText(context, "Saved to Inbox", Toast.LENGTH_SHORT).show()
    }

    fun send(prompt: String) {
        val pkg = claude?.packageName ?: return
        if (prompt.isBlank()) { repo.launch(claude); return }
        if (!repo.askClaude(pkg, prompt)) repo.launch(claude)
        text = ""; focus.clearFocus()
    }

    Column(modifier.fillMaxWidth().glass().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClaudeSpark()
            Spacer(Modifier.width(10.dp))
            Text("Claude", style = Type.body)
            Spacer(Modifier.weight(1f))
            Chip(Icons.Rounded.ContentPaste, "Ask about clipboard") {
                val clip = context.getSystemService(ClipboardManager::class.java)
                    .primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                if (clip.isBlank()) Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                else send(clip)
            }
            Spacer(Modifier.width(8.dp))
            Chip(Icons.Rounded.OpenInNew, "Open Claude") { claude?.let(repo::launch) }
        }
        Spacer(Modifier.height(14.dp))
        // Voice capture: the meter, processing state, preview and errors. The mic button below stays put while recording.
        VoicePanel(voice, onSave = { items ->
            scope.launch { ItemStore.get(context).add(items) }
            voice.saved()
            Toast.makeText(context, if (items.size == 1) "Saved to Inbox" else "Saved ${items.size} Items to Inbox", Toast.LENGTH_SHORT).show()
        })
        if (confirming && text.isNotBlank()) {
            SaveConfirm(text = text, onSave = saveWithPermission, onBack = { confirming = false })
        } else if (voice.state is VoiceState.Idle || voice.state is VoiceState.Recording) Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Sakin.control)
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) Text("Ask Claude anything…", style = Type.body.copy(color = Sakin.inkFaint))
                BasicTextField(
                    value = text, onValueChange = { text = it },
                    textStyle = Type.body, cursorBrush = SolidColor(Sakin.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send(text) }),
                    maxLines = 3, modifier = Modifier.fillMaxWidth()
                )
            }
            VoiceMicButton(voice)
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Sakin.control)
                    .clickable(enabled = text.isNotBlank()) { focus.clearFocus(); confirming = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.BookmarkAdd, "Save to Inbox", modifier = Modifier.size(20.dp),
                    tint = if (text.isBlank()) Sakin.inkFaint else Sakin.ink)
            }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Sakin.claude).clickable { send(text) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Ask Claude", tint = Sakin.onClaude) }
        }
    }
}

@Composable
private fun Chip(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(Sakin.control).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = Sakin.inkSoft, modifier = Modifier.size(18.dp)) }
}
