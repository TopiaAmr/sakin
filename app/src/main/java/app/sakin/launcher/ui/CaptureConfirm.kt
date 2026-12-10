package app.sakin.launcher.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
    // The time is worked out again when Save is tapped (the owner may have waited). If the shown time has
    // passed by then, [rolledTo] holds the next occurrence and the owner confirms it with another tap.
    var rolledTo by remember(text) { mutableStateOf<Long?>(null) }
    var passed by remember(text) { mutableStateOf(false) }
    val shownDue = rolledTo ?: parsed.dueAt

    Column(modifier.fillMaxWidth()) {
        Text(highlighted(text, parsed.pieces, Sakin.claude.copy(alpha = 0.35f)), style = Type.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Sakin.control).border(1.dp, Sakin.glassStroke, RoundedCornerShape(14.dp)).padding(3.dp)) {
            listOf(ItemKind.NOTE to "Note", ItemKind.TASK to "Task").forEach { (k, label) ->
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                        .background(if (kind == k) Sakin.ink.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { kind = k }.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { Text(label, style = Type.body.copy(color = if (kind == k) Sakin.ink else Sakin.inkSoft)) }
            }
        }

        if (kind == ItemKind.TASK && shownDue != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Tap to ignore the time (the Task is then saved without one).
                Row(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(if (keepTime) Sakin.claude.copy(alpha = 0.22f) else Sakin.control)
                        .clickable { keepTime = !keepTime; passed = false }.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Schedule, null, tint = if (keepTime) Sakin.accent else Sakin.inkFaint, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        formatDue(context, shownDue, now),
                        style = Type.small.copy(color = if (keepTime) Sakin.ink else Sakin.inkFaint,
                            textDecoration = if (keepTime) null else TextDecoration.LineThrough)
                    )
                }
                if (keepTime) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (removePhrase) "Time removed from text" else "Take time out of text",
                        style = Type.small.copy(color = if (removePhrase) Sakin.accent else Sakin.inkSoft),
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { removePhrase = !removePhrase }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (passed && kind == ItemKind.TASK) {
            Spacer(Modifier.height(8.dp))
            Text(
                if (shownDue != null) "That time has passed. Moved to the next one; tap Save to keep it, or tap the time to drop it."
                else "That time has passed. Save to keep the Task without a time.",
                style = Type.small.copy(color = Sakin.accent)
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text("Back", style = Type.body.copy(color = Sakin.inkSoft),
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onBack).padding(horizontal = 14.dp, vertical = 10.dp))
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(Sakin.claudeButton)
                    .clickable {
                        val tapped = System.currentTimeMillis()
                        val fresh = TimeParser.parse(text, tapped)
                        val wantsTime = kind == ItemKind.TASK && keepTime
                        if (wantsTime && shownDue != null && shownDue <= tapped) {
                            // Shown time is already behind us: show the rolled-forward one instead of saving a Task that never rings.
                            rolledTo = fresh.dueAt; passed = true
                            if (fresh.dueAt == null) keepTime = false
                        } else {
                            val due = fresh.dueAt.takeIf { wantsTime }
                            val title = if (due != null && removePhrase) TimeParser.stripPhrase(text, fresh) else text
                            onSave(NewItem(kind, title, due, null, ItemSource.TYPED))
                        }
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Check, null, tint = Sakin.onClaude, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save", style = Type.body.copy(color = Sakin.onClaude))
            }
        }
    }
}

private fun highlighted(text: String, pieces: List<IntRange>, mark: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    pieces.sortedBy { it.first }.forEach { r ->
        if (r.first < at || r.last >= text.length) return@forEach
        append(text.substring(at, r.first))
        withStyle(SpanStyle(background = mark)) { append(text.substring(r.first, r.last + 1)) }
        at = r.last + 1
    }
    append(text.substring(at))
}

/**
 * Wraps a save callback. The Item is saved first, always; then, for a Task with a time, the permissions its
 * reminder needs are asked for: notifications (Android 13+, system dialog), then, the first time only, exact
 * alarms (system Settings screen).
 */
@Composable
fun rememberSaveWithPermission(onSave: (NewItem) -> Unit): (NewItem) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        Reminders.askForExactAlarmsOnce(context)
    }
    return { item ->
        onSave(item)
        if (item.kind == ItemKind.TASK && item.dueAt != null) {
            if (Reminders.needsNotificationPermission(context)) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else Reminders.askForExactAlarmsOnce(context)
        }
    }
}
