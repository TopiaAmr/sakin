package app.sakin.launcher.ui

import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sakin.launcher.CaptureActivity
import app.sakin.launcher.HomeState
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import app.sakin.launcher.items.Item
import app.sakin.launcher.items.NewItem
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    state: HomeState,
    repo: AppRepository,
    modifier: Modifier = Modifier,
    onToggleBackground: () -> Unit = {},
    /** All Items; Home shows the open Tasks that are due today or overdue (see [todayTasks]). */
    items: List<Item> = emptyList(),
    onCompleteTask: (Item) -> Unit = {},
    onOpenInbox: () -> Unit = {},
    onSaveItem: (NewItem) -> Unit = {},
    /** Quick action "Add expense": the host scrolls to Expenses and opens its add form. */
    onAddExpense: () -> Unit = {},
    /** True while Home is the current pager page; the Next meeting refresh pauses otherwise. */
    homeVisible: Boolean = true,
) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(1_000L * (60 - (now / 1000 % 60))) }
    }
    val is24h = android.text.format.DateFormat.is24HourFormat(context)
    val time = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", Locale.getDefault()).format(Date(now))
    val date = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date(now))
    val greeting = when (SimpleDateFormat("H", Locale.US).format(Date(now)).toInt()) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Rest well"
    }
    val noRipple = remember { MutableInteractionSource() }
    var meetingRowShown by remember { mutableStateOf(false) }

    // Everything on Home that sits straight on the sky keeps the light-on-dark palette in both themes. The glass
    // surfaces (Claude card, Quick-action circles, dock) switch to the theme's own palette with OnGlass.
    CompositionLocalProvider(LocalSakin provides SakinDark) {
    Column(
        modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp)
    ) {
        Spacer(Modifier.height(28.dp))
        Text(
            time, style = Type.clock,
            // Tap: alarms. Long-press: switch between the living background and the system wallpaper.
            modifier = Modifier.combinedClickable(noRipple, null, onLongClick = onToggleBackground) {
                context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        )
        Text(
            "$date  ·  $greeting", style = Type.date,
            modifier = Modifier.clickable(noRipple, null) {
                val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        )
        NextMeetingLine(homeVisible, onShown = { meetingRowShown = it })
        val today = remember(items, now) { todayTasks(items, now) }
        if (today.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            TodaySection(today, now, onCompleteTask, onOpenInbox)
        }
        Spacer(Modifier.height(if (today.isEmpty()) 20.dp else 14.dp))
        OnGlass { ClaudeCard(state.claude, repo, onSaveItem = onSaveItem) }
        Spacer(Modifier.height(10.dp))
        QuickActionsRow(repo, state.claude, onAddExpense = onAddExpense, onSaveItem = onSaveItem)

        Spacer(Modifier.weight(1f))

        Text("FOR NOW", style = Type.label)
        Spacer(Modifier.height(10.dp))
        if (!state.usageGranted) {
            Text(
                "Allow usage access so Sakin can learn your habits →",
                style = Type.small,
                modifier = Modifier.padding(vertical = 8.dp).clickable {
                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            )
        }
        // Next meeting, Quick actions and Today take room; show fewer suggested apps so the dock never gets pushed off screen.
        // Rows are ~44 dp (30 dp icon + padding); the Today, Next meeting and Quick-actions rows push the dock down by
        // roughly one app row each (Today: 14 + 16 header + 38 per task; Next meeting: 28; Quick actions: 10 + 48).
        // On 1008x2244 px at 2.625 density (855 dp tall) that leaves room for 6 apps with nothing else shown, so:
        // 6 - Today rows - 1 (meeting line or calendar prompt visible) - 1 (Quick actions), never below 2.
        val appCount = (6 - today.size - (if (meetingRowShown) 1 else 0) - 1).coerceAtLeast(2)
        state.smart.take(appCount).forEach { app -> SmartRow(app, repo) }

        Spacer(Modifier.height(16.dp))
        OnGlass { Dock(state.dock, repo) }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Sakin.inkFaint))
        }
        Spacer(Modifier.height(10.dp))
    }
    }
}

/** Open Tasks due today or overdue, oldest due first, at most 3. */
internal fun todayTasks(items: List<Item>, now: Long): List<Item> {
    val zone = java.time.ZoneId.systemDefault()
    val endOfToday = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
        .atStartOfDay(zone).toInstant().toEpochMilli()
    return items.filter { it.isTask && !it.isDone && it.dueAt != null && it.dueAt < endOfToday }
        .sortedBy { it.dueAt }.take(3)
}

@Composable
private fun TodaySection(tasks: List<Item>, now: Long, onComplete: (Item) -> Unit, onOpenInbox: () -> Unit) {
    val context = LocalContext.current
    val clock = java.time.format.DateTimeFormatter.ofPattern(
        if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault()
    )
    val startOfToday = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    Column(Modifier.fillMaxWidth()) {
        Text("TODAY", style = Type.label, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onOpenInbox))
        Spacer(Modifier.height(4.dp))
        tasks.forEach { t ->
            val overdue = t.dueAt!! < now
            Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { onComplete(t) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape)
                            .border(1.5.dp, if (overdue) Sakin.claude else Sakin.inkSoft, CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Check, "Mark done", tint = Color.Transparent, modifier = Modifier.size(14.dp)) }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    t.text.lineSequence().first(), style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable(onClick = onOpenInbox)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (t.dueAt < startOfToday) "overdue" else clock.format(java.time.Instant.ofEpochMilli(t.dueAt).atZone(java.time.ZoneId.systemDefault())),
                    style = Type.small.copy(color = if (overdue) Sakin.claude else Sakin.inkSoft)
                )
            }
        }
    }
}

@Composable
private fun SmartRow(app: AppEntry, repo: AppRepository) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { repo.launch(app) }
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(app, repo, 30.dp)
        Spacer(Modifier.width(16.dp))
        Text(app.label, style = Type.appRow, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The dock: four apps, then the Capture slot at the right end so the apps keep their positions.
 * Five equal slots; each has a touch area up to 56 dp wide and a disc of 6/7 of it (48 dp at full size), so on a
 * 384 dp screen nothing changes size, and below 352 dp the discs shrink a little and stay circles.
 */
@Composable
private fun Dock(apps: List<AppEntry>, repo: AppRepository) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(32.dp)).padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        apps.forEach { app ->
            DockSlot(onClick = { repo.launch(app) }) { AppIcon(app, repo, Dp.Unspecified, Modifier.fillMaxSize(0.857f), app.label) }
        }
        // Fewer than four apps: keep Capture right-most.
        if (apps.size < 4) Spacer(Modifier.weight((4 - apps.size).toFloat()))
        // Not an app: fixed, never removable or draggable. Tap: Capture pop-up. Long-press: opens it already recording.
        CaptureSlot(
            onTap = { context.startActivity(CaptureActivity.intent(context, startVoice = false)) },
            onHold = { context.startActivity(CaptureActivity.intent(context, startVoice = true)) },
        )
    }
}

/** One dock slot: an equal share of the row, with a round touch area of at most 56 dp. */
@Composable
private fun RowScope.DockSlot(onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(Modifier.weight(1f).height(56.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.widthIn(max = 56.dp).fillMaxWidth().aspectRatio(1f).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { icon() }
    }
}

/** Round glass Capture slot, the same 56 dp touch area and 48 dp disc as a dock app, with the accent icon so it reads as an action. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.CaptureSlot(onTap: () -> Unit, onHold: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(Modifier.weight(1f).height(56.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.widthIn(max = 56.dp).fillMaxWidth().aspectRatio(1f).clip(CircleShape)
                .semantics { contentDescription = "Capture (hold to record)" }
                .combinedClickable(
                    role = Role.Button,
                    onClickLabel = "Capture",
                    onClick = onTap,
                    onLongClickLabel = "Record voice capture",
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onHold() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxSize(0.857f).clip(CircleShape).background(Sakin.control).border(1.dp, Sakin.glassStroke, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.NoteAdd, contentDescription = null, tint = Sakin.accent, modifier = Modifier.fillMaxSize(0.5f))
            }
        }
    }
}
