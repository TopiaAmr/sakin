package app.sakin.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VideoCall
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.sp
import app.sakin.launcher.settings.SakinSettings
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import app.sakin.launcher.items.ItemKind
import app.sakin.launcher.items.NewItem
import app.sakin.launcher.quickactions.QuickAction
import app.sakin.launcher.quickactions.QuickActions
import app.sakin.launcher.quickactions.TorchWatcher
import app.sakin.launcher.quickactions.isWebLink

private fun QuickAction.icon(torchOn: Boolean): ImageVector = when (this) {
    QuickAction.SCAN_QR -> Icons.Rounded.QrCodeScanner
    QuickAction.POMODORO -> Icons.Rounded.Timer
    QuickAction.CLIPBOARD_CLAUDE -> Icons.Rounded.ContentPasteGo
    QuickAction.ADD_EXPENSE -> Icons.Rounded.Payments
    QuickAction.TEAMS -> Icons.Rounded.VideoCall
    QuickAction.FLASHLIGHT -> if (torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff
    QuickAction.HOTSPOT -> Icons.Rounded.WifiTethering
    QuickAction.OUTLOOK_EMAIL -> Icons.Rounded.Email
}

/** Round icon buttons under the Claude card. Long-press any of them (or the gaps) to edit the set. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickActionsRow(
    repo: AppRepository,
    claude: AppEntry?,
    onAddExpense: () -> Unit,
    onSaveItem: (NewItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val settings by SakinSettings.get(context).state.collectAsState()
    var saved by remember { mutableStateOf(QuickActions.load(context)) }
    // "Add expense" has nothing to open while the Expenses page is off.
    val actions = saved.filter { it != QuickAction.ADD_EXPENSE || settings.expensesPage }
    var editing by remember { mutableStateOf(false) }
    var qrResult by remember { mutableStateOf<String?>(null) }
    var torchOn by remember { mutableStateOf(QuickActions.torchOn) }

    // The camera service lookup is slow: do it once, off the main thread, then start watching the torch.
    var torchProbed by remember { mutableStateOf(QuickActions.torchId != null) }
    LaunchedEffect(Unit) {
        if (!torchProbed) { withContext(Dispatchers.IO) { QuickActions.probeTorch(context) }; torchProbed = true }
    }
    DisposableEffect(torchProbed) {
        val watcher = TorchWatcher(context) { torchOn = it }
        if (torchProbed) watcher.start()
        onDispose { watcher.stop() }
    }

    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).combinedClickable(onClick = {}, onLongClick = { editing = true }),
        horizontalArrangement = if (actions.isEmpty()) Arrangement.Center else Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (actions.isEmpty()) Text("Hold to add quick actions", style = Type.small.copy(color = Sakin.inkFaint),
            modifier = Modifier.padding(vertical = 14.dp))
        actions.forEach { a ->
            val lit = a == QuickAction.FLASHLIGHT && torchOn
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Each circle is Home glass: frosted light with dark icons in the light theme.
            OnGlass {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(if (lit) Sakin.claude else Sakin.glass)
                        .combinedClickable(
                            onClick = {
                                QuickActions.perform(context, a, repo, claude, onQrResult = { qrResult = it }, onAddExpense = onAddExpense)
                            },
                            onLongClick = { editing = true },
                        ),
                    contentAlignment = Alignment.Center
                ) { Icon(a.icon(torchOn), a.label, tint = if (lit) Sakin.onClaude else Sakin.ink, modifier = Modifier.size(22.dp)) }
            }
            // Settings > Home > Quick actions labels: a small caption under the icon, on the sky.
            if (settings.quickActionLabels) Text(
                a.short, style = Type.small.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp).widthIn(max = 64.dp).clearAndSetSemantics { },
            )
            }
        }
    }

    if (editing) QuickActionsEditor(
        selected = saved,
        onChange = { saved = it; QuickActions.save(context, it) },
        onDone = { editing = false },
    )
    qrResult?.let { text ->
        QrResultSheet(
            text = text,
            onSaveNote = { onSaveItem(NewItem(ItemKind.NOTE, text)); Toast.makeText(context, "Saved to Inbox", Toast.LENGTH_SHORT).show(); qrResult = null },
            onDismiss = { qrResult = null },
        )
    }
}

@Composable
private fun SheetDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Composed under Home's sky palette; the sheet follows the Light/Dark setting.
        OnBase {
            DialogBarIcons(darkIcons = false) // over Home's dark sky
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Sakin.sheetCard)
                        .border(1.dp, Sakin.rowStroke, RoundedCornerShape(28.dp)).padding(20.dp)
                ) { content() }
            }
        }
    }
}

@Composable
private fun QrResultSheet(text: String, onSaveNote: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    SheetDialog(onDismiss) {
        Text("QR CODE", style = Type.label)
        Spacer(Modifier.height(8.dp))
        Text(text, style = Type.body, maxLines = 6, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isWebLink(text)) SheetButton("Open link", primary = true, Modifier.weight(1f)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(text.trim())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                onDismiss()
            }
            SheetButton("Copy", primary = false, Modifier.weight(1f)) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("QR code", text))
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                onDismiss()
            }
            SheetButton("Save as Note", primary = false, Modifier.weight(1f), onClick = onSaveNote)
        }
    }
}

@Composable
private fun SheetButton(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(if (primary) Sakin.claudeButton else Sakin.control)
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) { Text(label, style = Type.small.copy(color = if (primary) Sakin.onClaude else Sakin.ink), maxLines = 1) }
}

@Composable
private fun QuickActionsEditor(selected: List<QuickAction>, onChange: (List<QuickAction>) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val order = remember { mutableStateListOf<QuickAction>().apply { addAll(selected) } }
    val available = remember { QuickAction.entries.associateWith { QuickActions.isAvailable(context, it) } }
    SheetDialog(onDone) {
        Text("QUICK ACTIONS", style = Type.label)
        Spacer(Modifier.height(4.dp))
        Text("Pick up to ${QuickAction.MAX}, in the order you tap them.", style = Type.small)
        Spacer(Modifier.height(10.dp))
        QuickAction.entries.forEach { a ->
            val on = a in order
            val ok = available[a] == true
            val full = !on && order.size >= QuickAction.MAX
            val enabled = ok && !full
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = enabled || on) {
                        if (on) order.remove(a) else order.add(a)
                        onChange(order.toList())
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(a.icon(false), null, tint = if (enabled || on) Sakin.ink else Sakin.inkFaint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.label, style = Type.body.copy(color = if (enabled || on) Sakin.ink else Sakin.inkFaint))
                    if (!ok) Text(if (a == QuickAction.ADD_EXPENSE) "The Expenses page is off in Settings" else "Not available on this phone", style = Type.small.copy(color = Sakin.inkFaint))
                }
                Box(
                    Modifier.size(24.dp).clip(CircleShape).background(if (on) Sakin.claudeButton else Sakin.control),
                    contentAlignment = Alignment.Center
                ) { if (on) Icon(Icons.Rounded.Check, "Selected", tint = Sakin.onClaude, modifier = Modifier.size(16.dp)) }
            }
        }
        Spacer(Modifier.height(12.dp))
        SheetButton("Done", primary = true, Modifier.fillMaxWidth(), onDone)
    }
}
