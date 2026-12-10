package app.sakin.launcher.ui

import android.content.Context
import android.content.Intent
import app.sakin.launcher.items.Item
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Today 17:00", "Tomorrow 10:00", "Sun 14:30", "Yesterday 09:00", or "12 Dec 10:00". */
fun formatDue(context: Context, dueAt: Long, now: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val due = Instant.ofEpochMilli(dueAt).atZone(zone)
    val days = java.time.temporal.ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), due.toLocalDate())
    val clock = DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault())
        .format(due)
    val day = when {
        days == 0L -> "Today"
        days == 1L -> "Tomorrow"
        days == -1L -> "Yesterday"
        days in 2..6 -> DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(due)
        else -> DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()).format(due)
    }
    return "$day $clock"
}

/** Opens the Android share sheet with the Item's text. */
fun shareItem(context: Context, item: Item) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, item.text)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
