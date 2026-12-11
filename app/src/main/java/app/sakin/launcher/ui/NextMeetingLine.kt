package app.sakin.launcher.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sakin.launcher.calendar.Meeting
import app.sakin.launcher.calendar.NextMeetingSource
import app.sakin.launcher.calendar.nextMeetingLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PREFS = "settings"
private const val KEY_PROMPT_DISMISSED = "next_meeting_prompt_dismissed"
private const val KEY_ASKED = "next_meeting_permission_asked"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * One line under the date: `Next · 14:00 Sprint review · in 25 min` with a Join chip when the event has a link.
 * Until the owner grants calendar access it shows a quiet "Show your next meeting" prompt (dismissal is remembered).
 * Refreshes whenever Home is resumed and then every minute, off the main thread.
 */
@Composable
fun NextMeetingLine(
    /** Only true while Home is the current page; the refresh loop sleeps otherwise. */
    homeVisible: Boolean,
    modifier: Modifier = Modifier,
    /** Tells Home whether this line (meeting or permission prompt) takes a row, so it can size the app list. */
    onShown: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE) }
    var granted by remember { mutableStateOf(NextMeetingSource.hasPermission(context)) }
    val hintsEpoch by app.sakin.launcher.settings.SakinSettings.get(context).hintsEpoch.collectAsState()
    var dismissed by remember(hintsEpoch) { mutableStateOf(prefs.getBoolean(KEY_PROMPT_DISMISSED, false)) }
    var meeting by remember { mutableStateOf<Meeting?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Granting access in Settings must show the line as soon as the owner comes back.
    LifecycleResumeEffect(Unit) {
        granted = NextMeetingSource.hasPermission(context)
        onPauseOrDispose { }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        // A denial or back/outside tap is not a dismissal: the prompt stays until the owner taps ✕.
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
    }
    fun askOrOpenSettings() {
        val activity = context.findActivity()
        val blocked = prefs.getBoolean(KEY_ASKED, false) && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)
        if (blocked) {
            // Android won't show the dialog again; the owner has to allow it in the app's settings.
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        } else ask.launch(Manifest.permission.READ_CALENDAR)
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(granted, homeVisible) {
        if (!granted) { meeting = null; return@LaunchedEffect }
        if (!homeVisible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val t = System.currentTimeMillis()
                // Permission can be revoked in Settings while we're away.
                if (!NextMeetingSource.hasPermission(context)) { granted = false; break }
                meeting = withContext(Dispatchers.IO) { NextMeetingSource.query(context, t) }
                now = t
                delay(60_000L - t % 60_000L)
            }
        }
    }

    val m = meeting
    val shown = (granted && m != null) || (!granted && !dismissed)
    LaunchedEffect(shown) { onShown(shown) }
    when {
        granted && m != null -> {
            val is24h = android.text.format.DateFormat.is24HourFormat(context)
            val clock = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.getDefault()).format(Date(m.begin))
            Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    nextMeetingLine(m.title, clock, m.begin, now), style = Type.small, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(6.dp)).clickable {
                        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, m.eventId)
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, uri)
                                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, m.begin)
                                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, m.end)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }.padding(vertical = 4.dp)
                )
                if (m.joinUrl != null) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.heightIn(min = 28.dp).clip(RoundedCornerShape(14.dp)).background(JoinPillFill)
                            .clickable {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(m.joinUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("Join", style = Type.small.copy(color = JoinPillText)) }
                }
            }
        }
        !granted && !dismissed -> Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Show your next meeting here (stays on the phone) →", style = Type.small.copy(color = Sakin.inkFaint),
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { askOrOpenSettings() }
                    .padding(vertical = 4.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                "✕", style = Type.small.copy(color = Sakin.inkFaint),
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                    dismissed = true; prefs.edit().putBoolean(KEY_PROMPT_DISMISSED, true).apply()
                }.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        else -> Unit
    }
}
