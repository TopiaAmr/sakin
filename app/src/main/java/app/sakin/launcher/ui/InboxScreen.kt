package app.sakin.launcher.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.sakin.launcher.items.Item
import app.sakin.launcher.items.ItemKind
import app.sakin.launcher.items.Reminders
import app.sakin.launcher.items.TimeParser
import app.sakin.launcher.voice.Recorder
import app.sakin.launcher.voice.RecordingPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The Inbox page: open Tasks (timed first, by time), then Notes (newest first), then a collapsed Done
 * section. Swipe right completes a Task, swipe left deletes (with Undo). Tap to edit, long-press to share.
 */
@Composable
fun InboxScreen(
    items: List<Item>,
    onSetDone: (Item, Boolean) -> Unit,
    onDelete: (Item) -> Unit,
    /** The Item deleted last, restorable for a few seconds; owned by the ViewModel so the page can come and go. */
    undo: Item?,
    onUndo: () -> Unit,
    onEdit: (id: Long, kind: ItemKind, text: String, dueAt: Long?) -> Unit,
    modifier: Modifier = Modifier,
    /** An Item the Search panel asked to open: its editor shows as soon as the Item is in [items]. */
    openItemId: Long? = null,
    onOpenItemHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var doneOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Item?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    LaunchedEffect(openItemId, items) {
        if (openItemId != null) {
            items.firstOrNull { it.id == openItemId }?.let { editing = it }
            onOpenItemHandled()
        }
    }

    val q = query.trim()
    val shown = remember(items, q) { if (q.isEmpty()) items else items.filter { it.text.contains(q, ignoreCase = true) } }
    val tasks = remember(shown) {
        shown.filter { it.isTask && !it.isDone }
            .sortedWith(compareBy<Item> { it.dueAt == null }.thenBy { it.dueAt ?: 0L }.thenByDescending { it.createdAt })
    }
    val notes = remember(shown) { shown.filter { it.kind == ItemKind.NOTE }.sortedByDescending { it.createdAt } }
    val done = remember(shown) { shown.filter { it.isDone }.sortedByDescending { it.doneAt } }
    val now = System.currentTimeMillis()

    // Timed reminders ring best with exact alarms, which the owner has to allow in Settings.
    val needsExact = remember(items, resumeTick) {
        Reminders.enabled(context) && items.any { it.isTask && !it.isDone && (it.dueAt ?: 0L) > System.currentTimeMillis() } && !Reminders.canScheduleExact(context)
    }

    Box(modifier.fillMaxSize().background(Sakin.page)) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "head") {
                Column {
                    Spacer(Modifier.height(28.dp))
                    Text("INBOX", style = Type.label)
                    Spacer(Modifier.height(12.dp))
                    SearchField(query) { query = it }
                }
            }

            if (needsExact) item(key = "exact") {
                Text(
                    "Allow exact alarms so reminders ring on time →", style = Type.small.copy(color = Sakin.accent),
                    modifier = Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).clickable {
                        runCatching {
                            context.startActivity(
                                Reminders.exactAlarmSettingsIntent(context)
                            )
                        }
                    }.padding(14.dp)
                )
            }

            if (items.isEmpty()) item(key = "empty") {
                Text("Nothing saved yet. Tap the Capture button in the Home dock (hold it to record), or type in the Claude card and tap Save.",
                    style = Type.small, modifier = Modifier.padding(top = 8.dp))
            } else if (q.isNotEmpty() && shown.isEmpty()) item(key = "nomatch") {
                Text("No match.", style = Type.small, modifier = Modifier.padding(top = 8.dp))
            }

            if (tasks.isNotEmpty()) {
                item(key = "h-tasks") { SectionLabel("TASKS  ·  ${tasks.size}") }
                items(tasks, key = { "${it.id}-open" }) { ItemRow(it, now, onSetDone, onDelete, { editing = it }) }
            }
            if (notes.isNotEmpty()) {
                item(key = "h-notes") { SectionLabel("NOTES  ·  ${notes.size}") }
                items(notes, key = { "${it.id}-note" }) { ItemRow(it, now, onSetDone, onDelete, { editing = it }) }
            }
            if (done.isNotEmpty()) {
                item(key = "h-done") {
                    // While searching, matches inside Done are shown instead of hidden behind the fold.
                    val open = doneOpen || q.isNotEmpty()
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { doneOpen = !doneOpen }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("DONE  ·  ${done.size}", style = Type.label, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.KeyboardArrowDown, if (open) "Hide Done" else "Show Done", tint = Sakin.inkFaint,
                            modifier = Modifier.size(20.dp).rotate(if (open) 180f else 0f))
                    }
                }
                if (doneOpen || q.isNotEmpty()) {
                    items(done, key = { "${it.id}-done" }) { ItemRow(it, now, onSetDone, onDelete, { editing = it }) }
                }
            }
            item(key = "tail") { Spacer(Modifier.height(96.dp)) }
        }

        if (undo != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp)).background(Sakin.raised)
                    .border(1.dp, Sakin.rowStroke, RoundedCornerShape(18.dp)).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Deleted", style = Type.body, modifier = Modifier.weight(1f))
                Text("Undo", style = Type.body.copy(color = Sakin.accent),
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onUndo)
                        .padding(horizontal = 16.dp, vertical = 14.dp))
            }
        }
    }

    editing?.let { item ->
        ItemEditor(
            item = item,
            onDismiss = { editing = null },
            onSave = { kind, text, due -> onEdit(item.id, kind, text, due); editing = null },
            onDelete = { editing = null; onDelete(item) },
        )
    }
}

/** Replays the Recording of a Voice capture. Hidden once the file has been cleaned up (7 days). */
@Composable
private fun RecordingButton(path: String) {
    val context = LocalContext.current
    // The file check is disk I/O: done off the main thread, not while composing.
    val exists by produceState(false, path) { value = withContext(Dispatchers.IO) { Recorder.resolve(context, path) != null } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { RecordingPlayer.stop() }
    if (!exists) return
    val playing = RecordingPlayer.playing == path
    DisposableEffect(path) { onDispose { if (RecordingPlayer.playing == path) RecordingPlayer.stop() } }
    Icon(
        if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
        if (playing) "Stop recording" else "Play recording", tint = Sakin.inkSoft,
        modifier = Modifier.size(40.dp).clip(CircleShape).clickable {
            if (!RecordingPlayer.toggle(context, path)) Toast.makeText(context, "That Recording is no longer on the phone", Toast.LENGTH_SHORT).show()
        }.padding(9.dp)
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = Type.label, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = Sakin.inkFaint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search", style = Type.body.copy(color = Sakin.inkFaint))
            BasicTextField(
                query, onChange, singleLine = true, textStyle = Type.body, cursorBrush = SolidColor(Sakin.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear search", tint = Sakin.inkSoft,
            modifier = Modifier.size(18.dp).clip(CircleShape).clickable { onChange("") })
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ItemRow(
    item: Item,
    now: Long,
    onSetDone: (Item, Boolean) -> Unit,
    onDelete: (Item) -> Unit,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = item.isTask && !item.isDone, // only open Tasks can be completed
        onDismiss = { dir ->
            when (dir) {
                SwipeToDismissBoxValue.StartToEnd -> onSetDone(item, true)
                SwipeToDismissBoxValue.EndToStart -> onDelete(item)
                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
        backgroundContent = {
            val complete = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val delete = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))
                    .background(if (complete) Sakin.positive.copy(alpha = 0.35f) else if (delete) Sakin.danger.copy(alpha = 0.45f) else Color.Transparent)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (complete) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (complete) Icon(Icons.Rounded.Check, "Complete", tint = Sakin.ink)
                if (delete) Icon(Icons.Rounded.Delete, "Delete", tint = Sakin.ink)
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Sakin.row)
                .border(1.dp, Sakin.rowStroke, RoundedCornerShape(18.dp))
                .combinedClickable(onClick = onOpen, onLongClick = { shareItem(context, item) })
                .padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item.isTask) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onSetDone(item, !item.isDone) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape)
                            .then(if (item.isDone) Modifier.background(Sakin.positive) else Modifier.border(1.5.dp, Sakin.inkSoft, CircleShape)),
                        contentAlignment = Alignment.Center
                    ) { if (item.isDone) Icon(Icons.Rounded.Check, "Reopen", tint = Sakin.onPositive, modifier = Modifier.size(15.dp)) }
                }
            } else {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(Sakin.inkFaint))
                }
            }
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(
                    item.text, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = Type.body.copy(
                        color = if (item.isDone) Sakin.inkFaint else Sakin.ink,
                        textDecoration = if (item.isDone) TextDecoration.LineThrough else null
                    )
                )
                val sub = when {
                    item.isDone -> "Done " + formatDue(context, item.doneAt!!, now)
                    item.isTask && item.dueAt != null -> formatDue(context, item.dueAt, now)
                    else -> null
                }
                if (sub != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    val overdue = item.isTask && !item.isDone && item.dueAt != null && item.dueAt < now
                    if (item.isTask && !item.isDone) {
                        Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(13.dp),
                            tint = if (overdue) Sakin.accent else Sakin.inkSoft)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(sub, style = Type.small.copy(fontSize = 12.sp, color = if (overdue) Sakin.accent else Sakin.inkSoft))
                }
            }
            item.recordingPath?.let { RecordingButton(it) }
        }
    }
}

/** Edit text, switch Note/Task, set or clear the time, share, delete. */
@Composable
private fun ItemEditor(item: Item, onDismiss: () -> Unit, onSave: (ItemKind, String, Long?) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    var text by remember(item.id) { mutableStateOf(item.text) }
    var kind by remember(item.id) { mutableStateOf(item.kind) }
    var due by remember(item.id) { mutableStateOf(item.dueAt) }
    val now = System.currentTimeMillis()
    val detected = remember(text) { TimeParser.parse(text, now).dueAt }

    Dialog(onDismissRequest = onDismiss) {
        DialogBarIcons(darkIcons = !Sakin.dark)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Sakin.card)
                .border(1.dp, Sakin.glassStroke, RoundedCornerShape(28.dp)).padding(22.dp).imePadding()
        ) {
            Text(if (item.isDone) "DONE" else "EDIT", style = Type.label)
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                text, { text = it }, textStyle = Type.body, cursorBrush = SolidColor(Sakin.accent),
                modifier = Modifier.fillMaxWidth().height(110.dp)
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Sakin.control).border(1.dp, Sakin.glassStroke, RoundedCornerShape(14.dp)).padding(3.dp)) {
                listOf(ItemKind.NOTE to "Note", ItemKind.TASK to "Task").forEach { (k, label) ->
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                            .background(if (kind == k) Sakin.ink.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { kind = k }.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(label, style = Type.body.copy(color = if (kind == k) Sakin.ink else Sakin.inkSoft)) }
                }
            }
            if (kind == ItemKind.TASK) {
                Spacer(Modifier.height(10.dp))
                val d = due
                if (d != null) {
                    Chip(formatDue(context, d, now) + "   ✕", highlighted = true) { due = null }
                } else if (detected != null) {
                    Chip("Use " + formatDue(context, detected, now), highlighted = false) { due = detected }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Share, "Share", tint = Sakin.inkSoft,
                    modifier = Modifier.size(40.dp).clip(CircleShape).clickable { shareItem(context, item.copy(text = text)) }.padding(9.dp))
                Icon(Icons.Rounded.Delete, "Delete", tint = Sakin.inkSoft,
                    modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onDelete).padding(9.dp))
                Spacer(Modifier.weight(1f))
                Text("Cancel", style = Type.body.copy(color = Sakin.inkSoft),
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onDismiss).padding(horizontal = 14.dp, vertical = 10.dp))
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(Sakin.claudeButton)
                        .alpha(if (text.isBlank()) 0.4f else 1f)
                        .clickable(enabled = text.isNotBlank()) {
                            onSave(kind, text, if (kind == ItemKind.TASK) due else null) // only the edited fields; Done is not touched
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) { Text("Save", style = Type.body.copy(color = Sakin.onClaude)) }
            }
        }
    }
}

@Composable
private fun Chip(label: String, highlighted: Boolean, onClick: () -> Unit) {
    Text(
        label, style = Type.small.copy(color = if (highlighted) Sakin.ink else Sakin.accent),
        modifier = Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (highlighted) Sakin.claude.copy(alpha = 0.22f) else Sakin.control)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
    )
}
