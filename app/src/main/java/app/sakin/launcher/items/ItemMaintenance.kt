package app.sakin.launcher.items

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Housekeeping, run at app start, once a day (inexact alarm), and after reboot: delete old Done Tasks and
 * Recordings, put reminders back, and ring any reminder that was missed while the phone was off.
 * No WorkManager: one inexact daily alarm is enough and has nothing to configure.
 */
object ItemMaintenance {
    private const val ACTION_DAILY = "app.sakin.launcher.ITEMS_DAILY"

    /** Fire and forget, from app start. */
    fun start(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch { run(app) }
    }

    suspend fun run(context: Context) {
        val store = ItemStore.get(context)
        runCatching { store.cleanup() }
        runCatching { store.all().forEach { Reminders.sync(context, it) } }
        if (Reminders.enabled(context)) runCatching {
            store.missedReminders(System.currentTimeMillis()).forEach { Reminders.show(context, it); store.markNotified(it.id) }
        }
        runCatching { ensureDailyAlarm(context) }
    }

    /** Idempotent: re-registering replaces the same alarm. Around 03:30 local time; the system may shift it. */
    private fun ensureDailyAlarm(context: Context) {
        val first = ZonedDateTime.now(ZoneId.systemDefault()).with(LocalTime.of(3, 30)).let {
            if (it.isBefore(ZonedDateTime.now())) it.plusDays(1) else it
        }
        context.getSystemService(AlarmManager::class.java).setInexactRepeating(
            AlarmManager.RTC, first.toInstant().toEpochMilli(), AlarmManager.INTERVAL_DAY,
            PendingIntent.getBroadcast(
                context, 0, Intent(context, MaintenanceReceiver::class.java).setAction(ACTION_DAILY),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }
}

class MaintenanceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { ItemMaintenance.run(app) } finally { pending.finish() }
        }
    }
}
