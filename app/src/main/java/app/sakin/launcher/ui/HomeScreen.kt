package app.sakin.launcher.ui

import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import android.view.HapticFeedbackConstants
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

    // Apps (For now + dock apps) are hidden by default; a double-tap on empty space toggles them. Both flags persist.
    val prefs = remember { context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var appsVisible by remember { mutableStateOf(prefs.getBoolean(PREF_APPS_VISIBLE, false)) }
    // The one-time hint: pending until it has been shown once (or the user toggles), then never again.
    var hintPending by remember { mutableStateOf(!appsVisible && !prefs.getBoolean(PREF_HINT_SHOWN, false)) }
    LaunchedEffect(homeVisible) {
        if (homeVisible && hintPending) {
            prefs.edit().putBoolean(PREF_HINT_SHOWN, true).apply()
            delay(4_000L)
            hintPending = false
        }
    }
    val view = LocalView.current
    val toggleApps = {
        appsVisible = !appsVisible
        hintPending = false
        prefs.edit().putBoolean(PREF_APPS_VISIBLE, appsVisible).putBoolean(PREF_HINT_SHOWN, true).apply()
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    val toggleAppsNow by rememberUpdatedState(toggleApps)
    val toggleLabel = if (appsVisible) "Hide apps" else "Show apps"
    var meetingRowShown by remember { mutableStateOf(false) }

    // Everything on Home that sits straight on the sky keeps the light-on-dark palette in both themes. The glass
    // surfaces (Claude card, Quick-action circles, dock) switch to the theme's own palette with OnGlass.
    CompositionLocalProvider(LocalSakin provides SakinDark) {
    Column(
        modifier.fillMaxSize()
            .doubleTapOnEmptySpace { toggleAppsNow() }
            // TalkBack cannot double-tap on empty space, so the toggle is also a custom action (here and on the clock).
            .semantics { customActions = listOf(CustomAccessibilityAction(toggleLabel) { toggleAppsNow(); true }) }
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp)
    ) {
        Spacer(Modifier.height(28.dp))
        Text(
            time, style = Type.clock,
            // Tap: alarms. Long-press: switch between the living background and the system wallpaper.
            modifier = Modifier.combinedClickable(noRipple, null, onLongClick = onToggleBackground) {
                context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.semantics { customActions = listOf(CustomAccessibilityAction(toggleLabel) { toggleAppsNow(); true }) }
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

        // Fade + slide + expand; the weighted Spacer above absorbs the height, so nothing above it moves.
        AnimatedVisibility(
            visible = appsVisible,
            enter = fadeIn(tween(240)) + slideInVertically(tween(280)) { it / 5 } + expandVertically(tween(280), Alignment.Bottom),
            exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 5 } + shrinkVertically(tween(220), Alignment.Bottom),
        ) {
            Column {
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
            }
        }
        // One-time hint where "For now" was; fades after ~4 s (see the LaunchedEffect above) and never returns.
        AnimatedVisibility(
            visible = hintPending && !appsVisible,
            enter = fadeIn(tween(500)),
            exit = fadeOut(tween(700)),
        ) {
            Text("Double-tap to show apps  ·  swipe down to search", style = Type.small.copy(color = Sakin.inkFaint))
        }

        Spacer(Modifier.height(16.dp))
        OnGlass { Dock(state.dock, repo, appsVisible) }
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
 * The dock bar: four apps, then the Capture slot at the right end so the apps keep their positions.
 * Five equal slots; each has a touch area up to 56 dp wide and a disc of 6/7 of it (48 dp at full size), so on a
 * 384 dp screen nothing changes size, and below 352 dp the discs shrink a little and stay circles.
 *
 * With the apps hidden the bar is a pill around Capture alone, centred: 16 dp plus one slot wide, so the Capture
 * button ends up exactly in the middle. The bar is always 80 dp tall (12 + 56 + 12), hidden or not, so it never
 * moves relative to the gesture bar. The full-width row is laid out at its full width the whole time and only
 * clipped by the shrinking bar, so the apps are revealed (and fade) rather than squeezed.
 */
@Composable
private fun Dock(apps: List<AppEntry>, repo: AppRepository, appsVisible: Boolean) {
    val context = LocalContext.current
    val t by animateFloatAsState(if (appsVisible) 1f else 0f, tween(280), label = "dockApps")
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val full = maxWidth
        val pill = 16.dp + (full - 16.dp) / 5
        Box(Modifier.width(pill + (full - pill) * t).glass(RoundedCornerShape(32.dp))) {
            Row(
                Modifier.requiredWidth(full).align(Alignment.CenterEnd).padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (appsVisible || t > 0f) {
                    apps.forEach { app ->
                        DockSlot(Modifier.weight(1f).graphicsLayer { alpha = t }, onClick = { repo.launch(app) }) {
                            AppIcon(app, repo, Dp.Unspecified, Modifier.fillMaxSize(0.857f), app.label)
                        }
                    }
                    // Fewer than four apps: keep Capture right-most.
                    if (apps.size < 4) Spacer(Modifier.weight((4 - apps.size).toFloat()))
                } else {
                    Spacer(Modifier.weight(4f))
                }
                // Not an app: fixed, never removable or draggable. Tap: Capture pop-up. Long-press: opens it already recording.
                CaptureSlot(
                    onTap = { context.startActivity(CaptureActivity.intent(context, startVoice = false)) },
                    onHold = { context.startActivity(CaptureActivity.intent(context, startVoice = true)) },
                )
            }
        }
    }
}

/** One dock slot: an equal share of the row, with a round touch area of at most 56 dp. */
@Composable
private fun DockSlot(modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(modifier.height(56.dp), contentAlignment = Alignment.Center) {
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

private const val PREF_APPS_VISIBLE = "home_apps_visible"
private const val PREF_HINT_SHOWN = "home_apps_hint_shown"

/**
 * Calls [onDouble] on a double-tap on empty space: two quick taps close together that nothing took. Passive: it never
 * consumes and never waits, so a single tap does nothing here and clicks, long-presses, the pager's swipe and
 * SwipeGesture all behave as before. A press a child consumed (a button, a text field) never counts, nor does one that
 * moves past touch slop (a swipe) or is held to long-press time.
 */
private fun Modifier.doubleTapOnEmptySpace(onDouble: () -> Unit): Modifier = pointerInput(Unit) {
    val tracker = DoubleTapTracker(
        timeoutMs = viewConfiguration.doubleTapTimeoutMillis,
        minGapMs = viewConfiguration.doubleTapMinTimeMillis,
        slopPx = 100.dp.toPx(),
    )
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        var upTime = -1L
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.size > 1) break // multi-touch
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.isConsumed ||
                (change.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
            ) break
            if (!change.pressed) { upTime = change.uptimeMillis; break }
        }
        if (upTime >= 0) {
            if (tracker.onTap(down.uptimeMillis, upTime, down.position.x, down.position.y)) onDouble()
        } else tracker.reset()
    }
}
