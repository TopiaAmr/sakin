package app.sakin.launcher.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sakin.launcher.settings.GemmaModel
import app.sakin.launcher.settings.ModelSpec
import app.sakin.launcher.settings.ModelState
import app.sakin.launcher.settings.Sizes
import kotlinx.coroutines.launch

private enum class Confirm { NONE, DOWNLOAD, CANCEL, DELETE }

/** The Gemma model card of Voice & AI: download, pause, resume, cancel, delete. State comes from [GemmaModel]. */
@Composable
fun ModelCard() {
    val context = LocalContext.current
    val p = LocalSettingsPalette.current
    val model = remember { GemmaModel.get(context) }
    val state by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(Confirm.NONE) }
    // A resume or retry over mobile data asks first, like the first download.
    var metered by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { model.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { model.refresh() } }

    // Android 13+: the download's notification needs permission. Ask once, then go on whatever the answer.
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { scope.launch { model.start() } }
    fun begin() {
        val needs = android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needs) notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) else scope.launch { model.start() }
    }

    fun askToStart() { metered = model.onMeteredNetwork(); confirm = Confirm.DOWNLOAD }

    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Gemma 4 E2B", style = SettingsText.title(p).copy(fontSize = 18.sp))
            Spacer(Modifier.height(4.dp))
            when (val s = state) {
                ModelState.Checking -> Text("Looking for the model…", style = SettingsText.sub(p))
                ModelState.NotInstalled -> {
                    Text(
                        "The on-device AI behind Voice capture and Expenses. It is ${Sizes.human(ModelSpec.SIZE)}; once it is here, " +
                            "everything runs on the phone, offline.",
                        style = SettingsText.sub(p),
                    )
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Download Gemma 4 E2B (${Sizes.human(ModelSpec.SIZE)})", Modifier.fillMaxWidth()) { askToStart() }
                }
                is ModelState.Downloading -> {
                    val pct = Sizes.percent(s.bytes, s.total)
                    Text(
                        if (s.waiting) "Waiting for a network…  ·  $pct%" else if (s.retrying) "Retrying…  ·  $pct%" else "Downloading…  $pct%  ·  ${Sizes.mb(s.bytes)} of ${Sizes.mb(s.total)}",
                        style = SettingsText.sub(p),
                    )
                    Progress(s.bytes, s.total, "Download progress $pct percent")
                    Text("It keeps going if you leave Settings or turn the screen off.", style = SettingsText.sub(p))
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Pause", Modifier.weight(1f)) { model.pause() }
                        SecondaryButton("Cancel", Modifier.weight(1f), destructive = true) { confirm = Confirm.CANCEL }
                    }
                }
                is ModelState.Paused -> {
                    val pct = Sizes.percent(s.bytes, s.total)
                    Text("Paused  ·  $pct%  ·  ${Sizes.mb(s.bytes)} of ${Sizes.mb(s.total)}", style = SettingsText.sub(p))
                    Progress(s.bytes, s.total, "Paused at $pct percent")
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Resume", Modifier.weight(1f)) { askToStart() }
                        SecondaryButton("Cancel", Modifier.weight(1f), destructive = true) { confirm = Confirm.CANCEL }
                    }
                }
                ModelState.Verifying -> {
                    Text("Checking the file…", style = SettingsText.sub(p))
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Checking the downloaded file" },
                        color = p.accent, trackColor = p.control,
                    )
                }
                is ModelState.Installed -> {
                    Text("Installed  ·  ${s.name}  ·  ${Sizes.human(s.size)}", style = SettingsText.sub(p))
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton("Delete model", Modifier.fillMaxWidth(), destructive = true) { confirm = Confirm.DELETE }
                }
                is ModelState.Failed -> {
                    Text(s.message, style = SettingsText.sub(p).copy(color = p.destructive))
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Try again", Modifier.weight(1f)) { askToStart() }
                        SecondaryButton("Dismiss", Modifier.weight(1f)) { scope.launch { model.dismissError() } }
                    }
                }
            }
        }
    }

    val installed = state as? ModelState.Installed
    when (confirm) {
        Confirm.NONE -> Unit
        Confirm.DOWNLOAD -> SettingsDialog(
            title = "Download Gemma 4 E2B?",
            text = (if (metered) "You're on mobile data — ${Sizes.human(ModelSpec.SIZE)}.\n\n" else "") +
                "${Sizes.human(ModelSpec.SIZE)} will be downloaded from Hugging Face (huggingface.co) and needs about " +
                "${Sizes.human(ModelSpec.requiredFreeBytes(0))} of free space. It keeps going in the background and shows a " +
                "notification; you can pause it at any time.",
            confirmLabel = if (metered) "Use mobile data" else "Download",
            onConfirm = { confirm = Confirm.NONE; begin() },
            onDismiss = { confirm = Confirm.NONE },
        )
        Confirm.CANCEL -> SettingsDialog(
            title = "Cancel the download?",
            text = "What has been downloaded so far will be deleted. You can start again later.",
            confirmLabel = "Cancel download", destructive = true, dismissLabel = "Keep downloading",
            onConfirm = { confirm = Confirm.NONE; scope.launch { model.cancel() } },
            onDismiss = { confirm = Confirm.NONE },
        )
        Confirm.DELETE -> SettingsDialog(
            title = "Delete the Gemma model?",
            text = "Voice capture and AI categorisation stop working until you download it again. This frees " +
                "${Sizes.human(installed?.size ?: ModelSpec.SIZE)}.",
            confirmLabel = "Delete", destructive = true,
            onConfirm = { confirm = Confirm.NONE; scope.launch { model.delete() } },
            onDismiss = { confirm = Confirm.NONE },
        )
    }
}

@Composable
private fun Progress(bytes: Long, total: Long, description: String) {
    val p = LocalSettingsPalette.current
    Spacer(Modifier.height(10.dp))
    LinearProgressIndicator(
        progress = { if (total <= 0) 0f else (bytes.toFloat() / total).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        color = p.accent, trackColor = p.control,
    )
    Spacer(Modifier.height(10.dp))
}

/** A confirmation dialog in the Settings palette. */
@Composable
fun SettingsDialog(
    title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit,
    destructive: Boolean = false, dismissLabel: String = "Cancel",
) {
    val p = LocalSettingsPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.background,
        title = { Text(title, style = TextStyle(fontSize = 20.sp, color = p.ink)) },
        text = { Text(text, style = SettingsText.sub(p)) },
        confirmButton = { DialogButton(confirmLabel, if (destructive) p.destructive else p.accent, onConfirm) },
        dismissButton = { DialogButton(dismissLabel, p.inkSoft, onDismiss) },
    )
}

@Composable
private fun DialogButton(label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = TextStyle(fontSize = 15.sp, color = color, fontWeight = FontWeight.Medium)) }
}
