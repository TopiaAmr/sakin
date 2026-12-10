package app.sakin.launcher.calendar

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import android.provider.CalendarContract.Instances as I
import java.net.URLDecoder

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
private val urlPartsRegex = Regex("""^https?://([^/:?#]+)(?::\d+)?([^?#]*)(?:\?([^#]*))?""", RegexOption.IGNORE_CASE)
private val meetCodePath = Regex("""^/[a-z]{3}-[a-z]{4}-[a-z]{3}(/.*)?$""")

private data class UrlParts(val host: String, val path: String, val query: String)

private fun parseUrl(url: String): UrlParts? {
    val m = urlPartsRegex.find(url) ?: return null
    return UrlParts(m.groupValues[1].lowercase(), m.groupValues[2], m.groupValues[3])
}

private fun hostIs(host: String, domain: String) = host == domain || host.endsWith(".$domain")

private fun queryParam(query: String, name: String): String? =
    query.split('&').firstNotNullOfOrNull { kv ->
        val i = kv.indexOf('=')
        if (i > 0 && kv.substring(0, i) == name) {
            runCatching { URLDecoder.decode(kv.substring(i + 1), "UTF-8") }.getOrNull()
        } else null
    }

/** Strips Outlook Safe Links and google.com/url redirects (repeatedly), returning the real destination. */
internal fun unwrapRedirect(url: String): String {
    var current = url
    repeat(3) {
        val p = parseUrl(current) ?: return current
        val inner = when {
            hostIs(p.host, "safelinks.protection.outlook.com") -> queryParam(p.query, "url")
            p.host == "google.com" || p.host == "www.google.com" -> if (p.path == "/url") queryParam(p.query, "q") else null
            else -> null
        }
        if (inner == null || !inner.startsWith("http", ignoreCase = true)) return current
        current = inner
    }
    return current
}

/** How join-like [url] is: 0 = not a meeting link, higher = more clearly one. Needs a join-shaped path, not just a host. */
internal fun joinScore(url: String): Int {
    val p = parseUrl(url) ?: return 0
    val path = p.path
    return when {
        (hostIs(p.host, "teams.microsoft.com") || hostIs(p.host, "teams.live.com") || hostIs(p.host, "teams.cloud.microsoft")) -> when {
            p.host.startsWith("dialin.") || path.contains("meetingOptions", ignoreCase = true) -> 0
            path.startsWith("/l/meetup-join/") -> 100
            path.startsWith("/meet/") || path.startsWith("/l/meet/") -> 90
            else -> 0
        }
        hostIs(p.host, "zoom.us") || hostIs(p.host, "zoom.com") || hostIs(p.host, "zoomgov.com") -> when {
            path.startsWith("/j/") -> 100
            path.startsWith("/my/") -> 80
            else -> 0
        }
        p.host == "meet.google.com" -> if (meetCodePath.matches(path)) 100 else 0
        else -> 0
    }
}

/** Whether [url] is a Teams, Meet or Zoom meeting link. */
internal fun isJoinUrl(url: String): Boolean = joinScore(url) > 0

/**
 * The most join-like link across [fields] (ties go to the earlier field), or null. Redirect wrappers
 * (Outlook Safe Links, google.com/url) are removed and HTML-escaped ampersands fixed first.
 */
internal fun findJoinLink(vararg fields: String?): String? {
    var best: String? = null
    var bestScore = 0
    for (field in fields) {
        if (field.isNullOrBlank()) continue
        for (m in urlRegex.findAll(field)) {
            val raw = m.value.trimEnd('.', ',', ';', ':', '!', '>').replace("&amp;", "&")
            val url = unwrapRedirect(raw).trimEnd('.', ',', ';', ':', '!', '>')
            val score = joinScore(url)
            if (score > bestScore) { best = url; bestScore = score }
        }
    }
    return best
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

/** Outlook marks cancelled meetings by prefixing the title. */
internal fun isCanceledTitle(title: String): Boolean {
    val t = title.trimStart()
    return t.startsWith("Canceled:", ignoreCase = true) || t.startsWith("Cancelled:", ignoreCase = true)
}

private const val FRESH_MS = 15 * 60_000L
private const val SHORT_MS = 60 * 60_000L

/**
 * The meeting to show. An event in progress wins only while it is fresh (started up to 15 minutes ago) or short
 * (60 minutes or less): a long block that began hours ago shouldn't hide what is coming. Otherwise the soonest
 * upcoming event wins; if nothing is upcoming, a long event in progress is still better than nothing.
 */
internal fun pickNext(meetings: List<Meeting>, now: Long): Meeting? {
    val open = meetings.filter { it.end > now }.sortedWith(compareBy({ it.begin }, { it.end }))
    val running = open.filter { it.begin <= now }
    val upcoming = open.filter { it.begin > now }
    val relevant = running.firstOrNull { now - it.begin <= FRESH_MS || it.end - it.begin <= SHORT_MS }
    return relevant ?: upcoming.firstOrNull() ?: running.firstOrNull()
}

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
            I.EVENT_ID, I.TITLE, I.BEGIN, I.END, I.ALL_DAY, I.SELF_ATTENDEE_STATUS, I.STATUS,
            I.EVENT_LOCATION, I.DESCRIPTION, I.CUSTOM_APP_URI, I.AVAILABILITY, I.CALENDAR_ACCESS_LEVEL,
        )
        val found = ArrayList<Meeting>()
        runCatching {
            context.contentResolver.query(uri, projection, "${I.VISIBLE} = 1", null, "${I.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(4) == 1) continue // all-day
                    if (c.getInt(5) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    if (c.getInt(6) == CalendarContract.Events.STATUS_CANCELED) continue
                    if (c.getInt(10) == CalendarContract.Events.AVAILABILITY_FREE) continue // marked free
                    // Only the owner's own calendars, not shared or colleague ones they can merely read.
                    if (c.getInt(11) < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                    val title = c.getString(1).orEmpty()
                    if (isCanceledTitle(title)) continue
                    found += Meeting(
                        eventId = c.getLong(0), title = title, begin = c.getLong(2), end = c.getLong(3),
                        joinUrl = findJoinLink(c.getString(7), c.getString(9), c.getString(8)),
                    )
                }
            }
        }
        return pickNext(found, now)
    }
}
