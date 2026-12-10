package app.sakin.launcher.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.sakin.launcher.items.ItemKind
import app.sakin.launcher.items.ItemSource
import app.sakin.launcher.items.NewItem
import app.sakin.launcher.items.Reminders
import app.sakin.launcher.items.TimeParser

/**
 * Shown after tapping Save on the Claude card or in the Capture pop-up. The text is saved word for word; this
 * only lets the owner check the guessed kind, see the time that was found (highlighted), and decide whether
 * that phrase should also be taken out of the title. Default: keep the text exactly as typed.
 */
@Composable
fun SaveConfirm(
    text: String,
    onSave: (NewItem) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val now = remember(text) { System.currentTimeMillis() }
    val parsed = remember(text) { TimeParser.parse(text, now) }
    var kind by remember(text) { mutableStateOf(TimeParser.guessKind(text, now)) }
    var keepTime by remember(text) { mutableStateOf(true) }
    var removePhrase by remember(text) { mutableStateOf(false) }
    val due = parsed.dueAt.takeIf { kind == ItemKind.TASK && keepTime }

    Column(modifier.fillMaxWidth()) {
        Text(highlighted(text, parsed.pieces), style = Type.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(3.dp)) {
            listOf(ItemKind.NOTE to "Note", ItemKind.TASK to "Task").forEach { (k, label) ->
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                        .background(if (kind == k) Sakin.ink.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { kind = k }.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { Text(label, style = Type.body.copy(color = if (kind == k) Sakin.ink else Sakin.inkSoft)) }
            }
        }

        if (kind == ItemKind.TASK && parsed.dueAt != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Tap to ignore the time (the Task is then saved without one).
                Row(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(if (keepTime) Sakin.claude.copy(alpha = 0.22f) else Sakin.glass)
                        .clickable { keepTime = !keepTime }.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Schedule, null, tint = if (keepTime) Sakin.claude else Sakin.inkFaint, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        formatDue(context, parsed.dueAt, now),
                        style = Type.small.copy(color = if (keepTime) Sakin.ink else Sakin.inkFaint,
                            textDecoration = if (keepTime) null else TextDecoration.LineThrough)
                    )
                }
                if (keepTime) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (removePhrase) "Time removed from text" else "Take time out of text",
                        style = Type.small.copy(color = if (removePhrase) Sakin.claude else Sakin.inkSoft),
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { removePhrase = !removePhrase }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text("Back", style = Type.body.copy(color = Sakin.inkSoft),
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onBack).padding(horizontal = 14.dp, vertical = 10.dp))
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(Sakin.claude)
                    .clickable {
                        val title = if (due != null && removePhrase) TimeParser.stripPhrase(text, parsed) else text
                        onSave(NewItem(kind, title, due, null, ItemSource.TYPED))
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Check, null, tint = Sakin.ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save", style = Type.body)
            }
        }
    }
}

private fun highlighted(text: String, pieces: List<IntRange>): AnnotatedString = buildAnnotatedString {
    var at = 0
    pieces.sortedBy { it.first }.forEach { r ->
        if (r.first < at || r.last >= text.length) return@forEach
        append(text.substring(at, r.first))
        withStyle(SpanStyle(background = Sakin.claude.copy(alpha = 0.35f))) { append(text.substring(r.first, r.last + 1)) }
        at = r.last + 1
    }
    append(text.substring(at))
}

/**
 * Wraps a save callback: a Task with a time needs notification permission on Android 13+, so ask for it
 * (once, with the system dialog) right before saving. The Item is saved whatever the answer is.
 */
@Composable
fun rememberSaveWithPermission(onSave: (NewItem) -> Unit): (NewItem) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<NewItem?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let(onSave); pending = null
    }
    return { item ->
        if (item.kind == ItemKind.TASK && item.dueAt != null && Reminders.needsNotificationPermission(context)) {
            pending = item
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else onSave(item)
    }
}
