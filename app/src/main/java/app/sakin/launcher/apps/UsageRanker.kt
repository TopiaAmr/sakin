package app.sakin.launcher.apps

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * Ranks apps by how likely you are to open them *right now*.
 *
 * Every app launch in the last [lookbackDays] counts, weighted by:
 *  - closeness in time of day (a Gaussian over the circular 24h clock),
 *  - same kind of day (workday vs. weekend — Fri/Sat in Egypt),
 *  - recency (recent weeks count more than older ones).
 */
class UsageRanker(private val context: Context) {

    private val usm = context.getSystemService(UsageStatsManager::class.java)

    fun hasPermission(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun rank(
        candidates: Collection<String>,
        now: Calendar = Calendar.getInstance(),
        lookbackDays: Int = 28,
        exclude: Set<String> = emptySet(),
    ): List<String> {
        if (!hasPermission()) return emptyList()
        val end = now.timeInMillis
        val start = end - lookbackDays * DAY_MS
        val events = usm.queryEvents(start, end)
        val event = UsageEvents.Event()
        val scores = HashMap<String, Double>()
        val allowed = candidates.toHashSet()

        val nowMinute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val nowWeekend = now.isWeekend()
        val cal = Calendar.getInstance()
        var lastPkg: String? = null
        var lastTime = 0L

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            val pkg = event.packageName
            if (pkg !in allowed || pkg in exclude) continue
            // Collapse rapid re-resumes of the same app into one launch.
            if (pkg == lastPkg && event.timeStamp - lastTime < 60_000) continue
            lastPkg = pkg; lastTime = event.timeStamp

            cal.timeInMillis = event.timeStamp
            val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val d = circularDistance(minute, nowMinute) / 60.0 // hours
            val timeWeight = 0.25 + exp(-(d * d) / (2 * 1.5 * 1.5)) // floor keeps all-day favourites
            val dayWeight = if (cal.isWeekend() == nowWeekend) 1.0 else 0.55
            val ageDays = (end - event.timeStamp) / DAY_MS.toDouble()
            val recency = exp(-ageDays / 14.0)
            scores[pkg] = (scores[pkg] ?: 0.0) + timeWeight * dayWeight * recency
        }
        return scores.entries.sortedByDescending { it.value }.map { it.key }
    }

    private fun circularDistance(a: Int, b: Int): Int {
        val d = abs(a - b)
        return min(d, 24 * 60 - d)
    }

    private fun Calendar.isWeekend(): Boolean {
        val dow = get(Calendar.DAY_OF_WEEK)
        return dow == Calendar.FRIDAY || dow == Calendar.SATURDAY
    }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
