package app.sakin.launcher.items

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.sakin.launcher.MainActivity
import app.sakin.launcher.R
import app.sakin.launcher.settings.SakinSettings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reminders for Tasks that have a time. [ItemStore] calls [sync] after every change, so callers never
 * schedule anything themselves. Exact alarms when allowed; otherwise an inexact one that still fires in Doze.
 */
object Reminders {
    const val CHANNEL = "reminders"
    const val ACTION_FIRE = "app.sakin.launcher.REMINDER_FIRE"
    const val ACTION_DONE = "app.sakin.launcher.REMINDER_DONE"
    const val ACTION_SNOOZE = "app.sakin.launcher.REMINDER_SNOOZE"
    const val EXTRA_ID = "item_id"
    const val SNOOZE_MS = 3_600_000L
    private const val PREFS = "reminders"
    private const val KEY_EXACT_SEEN = "exact_seen"
    private const val KEY_EXACT_ASKED = "exact_asked"

    fun canScheduleExact(context: Context) = context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** The system screen where the owner allows exact alarms for this app. */
    fun exactAlarmSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens the exact-alarm screen, but only the first time and only if exact alarms are not allowed yet. */
    fun askForExactAlarmsOnce(context: Context) {
        if (!enabled(context)) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (canScheduleExact(context) || prefs.getBoolean(KEY_EXACT_ASKED, false)) return
        prefs.edit().putBoolean(KEY_EXACT_ASKED, true).apply()
        runCatching { context.startActivity(exactAlarmSettingsIntent(context)) }
    }

    /**
     * Android sends no broadcast when exact-alarm permission is taken away (and the system then drops our exact
     * alarms), so the app checks when it comes to the front. Cheap: one boolean compare; the re-sync only runs
     * when the answer differs from the last one seen.
     */
    fun resyncIfExactChanged(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = canScheduleExact(app)
        if (prefs.contains(KEY_EXACT_SEEN) && prefs.getBoolean(KEY_EXACT_SEEN, now) == now) return
        prefs.edit().putBoolean(KEY_EXACT_SEEN, now).apply()
        CoroutineScope(Dispatchers.IO).launch { runCatching { ItemStore.get(app).all().forEach { sync(app, it) } } }
    }

    /** Android 13+ asks for notification permission at runtime; Tasks with a time need it. */
    fun needsNotificationPermission(context: Context) =
        enabled(context) && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /** Settings > Capture & Tasks > Reminders. Off: nothing is scheduled, nothing rings; the Tasks and their times stay. */
    fun enabled(context: Context) = SakinSettings.get(context).value.reminders

    /** The Reminders switch changed: cancel every alarm (off) or put them all back (on). */
    fun onEnabledChanged(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch { runCatching { ItemStore.get(app).all().forEach { sync(app, it) } } }
    }

    /** Makes the alarm match the Item: scheduled for an open Task with a future time, cancelled otherwise. */
    fun sync(context: Context, item: Item) {
        val due = item.dueAt
        if (enabled(context) && item.kind == ItemKind.TASK && item.doneAt == null && due != null && due > System.currentTimeMillis()) {
            schedule(context, item.id, due)
        } else cancel(context, item.id)
        // The notification of a finished, deleted or moved Task should not linger.
        if (!(item.kind == ItemKind.TASK && item.doneAt == null && due != null)) cancelNotification(context, item.id)
    }

    fun cancel(context: Context, id: Long) {
        val pi = pending(context, ACTION_FIRE, id, PendingIntent.FLAG_NO_CREATE) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(pi)
        pi.cancel()
    }

    fun cancelNotification(context: Context, id: Long) {
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(id))
    }

    private fun schedule(context: Context, id: Long, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, ACTION_FIRE, id, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) // inexact, but not deferred by Doze
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** One PendingIntent per (action, Item): the data URI keeps them apart, so no request codes are needed. */
    private fun pending(context: Context, action: String, id: Long, flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ReminderReceiver::class.java).setAction(action)
                .setData(Uri.parse("sakin://item/$id")).putExtra(EXTRA_ID, id),
            flag or PendingIntent.FLAG_IMMUTABLE
        )

    private fun notificationId(id: Long) = 1_000_000 + id.toInt()

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Task reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Rings when a Task with a time is due"
                }
            )
        }
    }

    fun show(context: Context, item: Item) {
        if (!enabled(context)) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_OPEN_INBOX, true).setData(Uri.parse("sakin://open/${item.id}")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val time = item.dueAt?.let {
            DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault())
                .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
        }
        val b = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(item.text.lineSequence().first().take(100))
            .setContentText(time)
            .setStyle(android.app.Notification.BigTextStyle().bigText(item.text))
            .setCategory(android.app.Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
        item.dueAt?.let { b.setWhen(it).setShowWhen(true) }
        b.addAction(android.app.Notification.Action.Builder(null, "Done", pending(context, ACTION_DONE, item.id, PendingIntent.FLAG_UPDATE_CURRENT)).build())
        b.addAction(android.app.Notification.Action.Builder(null, "Snooze 1h", pending(context, ACTION_SNOOZE, item.id, PendingIntent.FLAG_UPDATE_CURRENT)).build())
        runCatching { context.getSystemService(NotificationManager::class.java).notify(notificationId(item.id), b.build()) }
    }
}

/** Alarm fired, or a Done / Snooze action was tapped on the notification. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1L)
        val action = intent.action
        if (id < 0 || action == null) return
        val app = context.applicationContext
        // Whatever happens to the Item, tapping Done or Snooze must clear its notification (it may be deleted already).
        if (action == Reminders.ACTION_DONE || action == Reminders.ACTION_SNOOZE) Reminders.cancelNotification(app, id)
        val pending = goAsync()
        // The receiver may be gone before a DB read finishes, so hold the broadcast open until it is done.
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = ItemStore.get(app)
                when (action) {
                    Reminders.ACTION_FIRE -> store.get(id)?.takeIf { Reminders.enabled(app) && it.kind == ItemKind.TASK && it.doneAt == null }?.let {
                        Reminders.show(app, it); store.markNotified(id)
                    }
                    Reminders.ACTION_DONE -> store.setDone(id, true)
                    Reminders.ACTION_SNOOZE -> store.snooze(id, System.currentTimeMillis() + Reminders.SNOOZE_MS)
                }
            } finally { pending.finish() }
        }
    }
}

/** After a reboot or an app update alarms are gone; also when exact alarms get allowed or refused. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { ItemMaintenance.run(app) } finally { pending.finish() }
        }
    }
}
