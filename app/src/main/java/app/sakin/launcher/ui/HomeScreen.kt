package app.sakin.launcher.ui

import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sakin.launcher.HomeState
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(state: HomeState, repo: AppRepository, modifier: Modifier = Modifier, onToggleBackground: () -> Unit = {}) {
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

    Column(
        modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp)
    ) {
        Spacer(Modifier.height(36.dp))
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
        Spacer(Modifier.height(28.dp))
        ClaudeCard(state.claude, repo)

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
        state.smart.forEach { app -> SmartRow(app, repo) }

        Spacer(Modifier.height(24.dp))
        Dock(state.dock, repo)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Sakin.inkFaint))
        }
        Spacer(Modifier.height(10.dp))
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

@Composable
private fun Dock(apps: List<AppEntry>, repo: AppRepository) {
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(32.dp)).padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        apps.forEach { app ->
            Box(Modifier.size(56.dp).clip(CircleShape).clickable { repo.launch(app) }, contentAlignment = Alignment.Center) {
                AppIcon(app, repo, 48.dp)
            }
        }
    }
}
