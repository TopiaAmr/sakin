package app.sakin.launcher.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.sakin.launcher.MainActivity
import app.sakin.launcher.settings.SakinSettings
import app.sakin.launcher.settings.SettingsSection
import androidx.compose.runtime.collectAsState
import app.sakin.launcher.items.ItemKind
import app.sakin.launcher.items.ItemSource
import app.sakin.launcher.items.NewItem
import app.sakin.launcher.items.Reminders
import app.sakin.launcher.voice.VoiceCapture
import app.sakin.launcher.voice.VoiceItem
import app.sakin.launcher.voice.VoiceState
import kotlinx.coroutines.delay

/**
 * The 🎙 button for a Voice capture. Tap to start and tap again to stop, or hold to talk and let go to stop.
 * While recording it turns into a stop button.
 */
@Composable
fun VoiceMicButton(voice: VoiceCapture, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 40.dp) {
    // Settings > Voice & AI > Voice capture off: no mic button at all.
    val on by SakinSettings.get(LocalContext.current).state.collectAsState()
    if (!on.voiceCapture) return
    val recording = voice.state is VoiceState.Recording
    Box(
        modifier.size(size).clip(CircleShape).background(if (recording) Sakin.recordRed else Sakin.control)
            .pointerInput(voice) {
                // Starts on a tap or a long-press, never on touch-down, so a pager swipe that begins on the button
                // can't open the microphone. Long-press = hold to talk: letting go stops, a cancelled press discards.
                var holding = false
                detectTapGestures(
                    onPress = {
                        holding = false
                        val released = tryAwaitRelease()
                        if (holding) {
                            holding = false
                            if (released) voice.finish() else voice.cancel()
                        }
                    },
                    onLongPress = {
                        if (voice.state is VoiceState.Recording) voice.finish()
                        else { holding = true; voice.begin() }
                    },
                    onTap = { if (voice.state is VoiceState.Recording) voice.finish() else voice.begin() },
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic,
            if (recording) "Stop recording" else "Voice capture",
            tint = if (recording) Sakin.onClaude else Sakin.ink, modifier = Modifier.size(size * 0.5f)
        )
    }
}

/**
 * Everything a Voice capture shows except the mic button: the recording meter, the processing state, the
 * preview and the calm error messages. Shows nothing while idle. [onSave] receives the Items to store.
 */
@Composable
fun VoicePanel(voice: VoiceCapture, onSave: (List<NewItem>) -> Unit, modifier: Modifier = Modifier) {
    when (val s = voice.state) {
        VoiceState.Idle -> Unit
        VoiceState.Recording -> RecordingMeter(voice, modifier)
        is VoiceState.AskPermission -> PermissionAsk(voice, s.denied, modifier)
        is VoiceState.Processing -> Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(s.stage, style = Type.body)
            Spacer(Modifier.height(4.dp))
            Text("Done on this phone. Nothing is sent anywhere.", style = Type.small)
            Spacer(Modifier.height(10.dp))
            TextButton("Cancel") { voice.cancel() }
        }
        is VoiceState.Preview -> VoicePreview(s.items, autoSave = voice.autoSave, leftTick = voice.leftTick, onSave = onSave, onDiscard = { voice.discard() }, modifier = modifier)
        is VoiceState.Failed -> Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            val context = LocalContext.current
            Text(s.message, style = Type.body)
            Spacer(Modifier.height(10.dp))
            if (s.needsModel) TextButton("Download the model in Settings →", accent = true) {
                runCatching { context.startActivity(MainActivity.settingsIntent(context, SettingsSection.VOICE_AI)) }
                voice.cancel()
            }
            TextButton("OK") { voice.cancel() }
        }
    }
}

@Composable
private fun RecordingMeter(voice: VoiceCapture, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Sakin.recordRed))
        Spacer(Modifier.width(10.dp))
        val s = (voice.elapsedMs / 1000).toInt()
        Text("%d:%02d".format(s / 60, s % 60), style = Type.body)
        Spacer(Modifier.width(14.dp))
        // Level meter: a bar that grows with loudness.
        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Sakin.control)) {
            Box(Modifier.fillMaxWidth(0.04f + 0.96f * voice.level).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Sakin.recordRed))
        }
        Spacer(Modifier.width(10.dp))
        TextButton("Cancel") { voice.cancel() }
    }
}

@Composable
private fun PermissionAsk(voice: VoiceCapture, denied: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            if (denied) "The microphone is off for Sakin. Turn it on in Settings to use Voice capture."
            else "Sakin needs the microphone to hear your Capture. The audio stays on this phone.",
            style = Type.body
        )
        Spacer(Modifier.height(10.dp))
        Row {
            TextButton("Not now") { voice.cancel() }
            Spacer(Modifier.width(8.dp))
            TextButton(if (denied) "Open Settings" else "Allow microphone", accent = true) {
                if (denied) runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } else voice.askPermissionAgain()
            }
        }
    }
}

@Composable
private fun TextButton(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Text(
        label, style = Type.body.copy(color = if (accent) Sakin.accent else Sakin.inkSoft),
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

private data class Draft(
    val kind: ItemKind, val text: String, val due: Long?, val keepDue: Boolean, val phrase: String?, val recordingPath: String?,
)

/**
 * What Gemma heard, as Items you can fix before they are saved. If no Item has a time, it saves itself after 10 s
 * (any touch stops the countdown). A time may be misheard (Arabic numbers especially), so with a time on any Item
 * nothing is saved until the owner taps Save.
 */
@Composable
fun VoicePreview(
    items: List<VoiceItem>,
    onSave: (List<NewItem>) -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    /** False = never save by itself (the owner always taps Save). */
    autoSave: Boolean = true,
    /** Changes when the screen was left; counts as a touch so the countdown stops. */
    leftTick: Int = 0,
) {
    val context = LocalContext.current
    val now = remember(items) { System.currentTimeMillis() }
    val rows = remember(items) {
        mutableStateListOf<Draft>().apply {
            items.forEach { add(Draft(it.item.kind, it.item.text, it.item.dueAt, true, it.timePhrase, it.item.recordingPath)) }
        }
    }
    val hasTime = rows.any { it.kind == ItemKind.TASK && it.due != null && it.keepDue }
    var touched by remember(items) { mutableStateOf(false) }
    var seconds by remember(items) { mutableIntStateOf(AUTO_SAVE_SECONDS) }

    fun build() = rows.filter { it.text.isNotBlank() }.map {
        NewItem(it.kind, it.text.trim(), it.due.takeIf { _ -> it.kind == ItemKind.TASK && it.keepDue }, it.recordingPath, ItemSource.VOICE)
    }

    // A Task with a time needs notification permission on Android 13+; ask right before saving.
    var pending by remember { mutableStateOf<List<NewItem>?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let(onSave); pending = null
    }
    fun save() {
        val out = build()
        if (out.isEmpty()) { onDiscard(); return }
        if (out.any { it.kind == ItemKind.TASK && it.dueAt != null } && Reminders.needsNotificationPermission(context)) {
            pending = out; permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else onSave(out)
    }

    LaunchedEffect(leftTick) { if (leftTick > 0) touched = true }
    val counting = autoSave && !touched && !hasTime
    LaunchedEffect(counting, items) {
        if (!counting) return@LaunchedEffect
        while (seconds > 0) { delay(1000); seconds-- }
        save()
    }

    Column(
        modifier.fillMaxWidth().pointerInput(items) {
            // Any touch, anywhere in the preview, stops the countdown (it never consumes the event).
            awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touched = true } }
        }
    ) {
        Text(if (rows.size == 1) "HEARD  ·  1 ITEM" else "HEARD  ·  ${rows.size} ITEMS", style = Type.label)
        Spacer(Modifier.height(10.dp))
        rows.forEachIndexed { i, row ->
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Sakin.control).padding(12.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    BasicTextField(
                        row.text, { rows[i] = row.copy(text = it) }, textStyle = Type.body, cursorBrush = SolidColor(Sakin.accent),
                        modifier = Modifier.weight(1f).padding(top = 4.dp)
                    )
                    Icon(Icons.Rounded.Close, "Remove", tint = Sakin.inkFaint,
                        modifier = Modifier.padding(start = 8.dp).size(28.dp).clip(CircleShape).clickable { rows.removeAt(i) }.padding(5.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Tap to flip Note / Task.
                    Text(
                        if (row.kind == ItemKind.TASK) "Task" else "Note", style = Type.small.copy(color = Sakin.ink),
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Sakin.ink.copy(alpha = 0.14f))
                            .clickable { rows[i] = row.copy(kind = if (row.kind == ItemKind.TASK) ItemKind.NOTE else ItemKind.TASK) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                    if (row.kind == ItemKind.TASK && row.due != null) {
                        Spacer(Modifier.width(8.dp))
                        // The time stands out: it is the part most likely to be misheard.
                        Row(
                            Modifier.weight(1f, fill = false).clip(RoundedCornerShape(14.dp))
                                .background(if (row.keepDue) Sakin.claude.copy(alpha = 0.28f) else Sakin.control)
                                .clickable { rows[i] = row.copy(keepDue = !row.keepDue) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(16.dp), tint = if (row.keepDue) Sakin.accent else Sakin.inkFaint)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                formatDue(context, row.due, now),
                                style = Type.body.copy(color = if (row.keepDue) Sakin.ink else Sakin.inkFaint,
                                    textDecoration = if (row.keepDue) null else TextDecoration.LineThrough)
                            )
                        }
                    }
                }
                if (row.kind == ItemKind.TASK && row.due != null && row.keepDue && !row.phrase.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("heard: “${row.phrase}”", style = Type.small.copy(color = Sakin.inkFaint))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    hasTime -> "Check the time, then tap Save."
                    !autoSave -> "Tap Save when it looks right."
                    counting -> "Saving in ${seconds}s. Touch anything to stop."
                    else -> ""
                },
                style = Type.small, modifier = Modifier.weight(1f)
            )
            TextButton("Discard") { onDiscard() }
            Spacer(Modifier.width(6.dp))
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(Sakin.claudeButton).clickable { save() }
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

private const val AUTO_SAVE_SECONDS = 10
