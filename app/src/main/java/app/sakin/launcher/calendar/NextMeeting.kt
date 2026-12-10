package app.sakin.launcher.calendar

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract

/** The soonest not-yet-ended event in the next 12 hours (see GLOSSARY: Next meeting). */
data class Meeting(
    val eventId: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    /** Teams, Meet or Zoom link found in the event, if any. */
    val joinUrl: String? = null,
)

private val urlRegex = Regex("""https?://[^\s<>"'\\)]+""", RegexOption.IGNORE_CASE)
private val hostRegex = Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE)
private val joinHosts = listOf("teams.microsoft.com", "teams.live.com", "meet.google.com", "zoom.us")

/** Whether [url] points at a Teams, Meet or Zoom meeting host (subdomains such as us02web.zoom.us count). */
internal fun isJoinUrl(url: String): Boolean {
    val host = hostRegex.find(url)?.groupValues?.get(1)?.lowercase() ?: return false
    return joinHosts.any { host == it || host.endsWith(".$it") }
}

/** First join link found in [fields] (searched in the given order), or null. HTML-escaped ampersands are fixed. */
internal fun findJoinLink(vararg fields: String?): String? {
    for (field in fields) {
        if (field.isNullOrBlank()) continue
        for (m in urlRegex.findAll(field)) {
            val url = m.value.trimEnd('.', ',', ';', ':', '!', '>').replace("&amp;", "&")
            if (isJoinUrl(url)) return url
        }
    }
    return null
}

/** `now`, `in 25 min`, `in 2 h`, `in 1 h 5 min`. Minutes round up, so "in 1 min" lasts until the start. */
internal fun relativeLabel(begin: Long, now: Long): String {
    val minutes = Math.floorDiv(begin - now + 59_999L, 60_000L)
    if (minutes <= 0) return "now"
    if (minutes < 60) return "in $minutes min"
    val h = minutes / 60
    val m = minutes % 60
    return if (m == 0L) "in $h h" else "in $h h $m min"
}

/** `Next · 14:00 Sprint review · in 25 min`; [clock] is the formatted start time. */
internal fun nextMeetingLine(title: String, clock: String, begin: Long, now: Long): String =
    "Next · $clock ${title.ifBlank { "(no title)" }} · ${relativeLabel(begin, now)}"

/** Soonest event that hasn't ended; an event in progress counts (it sorts first). */
internal fun pickNext(meetings: List<Meeting>, now: Long): Meeting? =
    meetings.filter { it.end > now }.minWithOrNull(compareBy({ it.begin }, { it.end }))

object NextMeetingSource {
    private const val WINDOW_MS = 12 * 60 * 60 * 1000L

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Blocking; call off the main thread. Null when nothing is coming or the calendar can't be read. */
    fun query(context: Context, now: Long = System.currentTimeMillis()): Meeting? {
        if (!hasPermission(context)) return null
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now); ContentUris.appendId(it, now + WINDOW_MS)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            CalendarContract.Instances.STATUS, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION, CalendarContract.Instances.CUSTOM_APP_URI,
        )
        val found = ArrayList<Meeting>()
        runCatching {
            context.contentResolver.query(
                uri, projection, "${CalendarContract.Instances.VISIBLE} = 1", null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(4) == 1) continue // all-day
                    if (c.getInt(5) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    if (c.getInt(6) == CalendarContract.Events.STATUS_CANCELED) continue
                    found += Meeting(
                        eventId = c.getLong(0), title = c.getString(1).orEmpty(),
                        begin = c.getLong(2), end = c.getLong(3),
                        joinUrl = findJoinLink(c.getString(7), c.getString(9), c.getString(8)),
                    )
                }
            }
        }
        return pickNext(found, now)
    }
}
