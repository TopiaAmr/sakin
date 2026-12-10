package app.sakin.launcher.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextMeetingTest {
    private val min = 60_000L

    @Test fun teamsLinkInDescription() {
        val d = "Join: <a href=\"https://teams.microsoft.com/l/meetup-join/19%3ameeting_abc?context=%7b%7d&amp;x=1\">click</a>"
        assertEquals("https://teams.microsoft.com/l/meetup-join/19%3ameeting_abc?context=%7b%7d&x=1", findJoinLink(null, d))
    }

    @Test fun locationBeatsDescription() {
        assertEquals(
            "https://meet.google.com/abc-defg-hij",
            findJoinLink("https://meet.google.com/abc-defg-hij", "https://zoom.us/j/123")
        )
    }

    @Test fun zoomSubdomainAndTrailingPunctuation() {
        assertEquals("https://us02web.zoom.us/j/123?pwd=x", findJoinLink("see https://us02web.zoom.us/j/123?pwd=x."))
    }

    @Test fun teamsLive() = assertTrue(isJoinUrl("https://teams.live.com/meet/9"))

    @Test fun lookalikeHostsRejected() {
        assertFalse(isJoinUrl("https://evilzoom.us/j/1"))
        assertFalse(isJoinUrl("https://zoom.us.evil.com/j/1"))
        assertNull(findJoinLink("https://example.com/meet", null, "Room 4"))
    }

    @Test fun noFields() = assertNull(findJoinLink(null, "", "  "))

    @Test fun relativeLabels() {
        val now = 1_000_000_000L
        assertEquals("now", relativeLabel(now, now))
        assertEquals("now", relativeLabel(now - 5 * min, now))
        assertEquals("in 25 min", relativeLabel(now + 25 * min, now))
        assertEquals("in 25 min", relativeLabel(now + 24 * min + 1, now))
        assertEquals("in 1 min", relativeLabel(now + 1, now))
        assertEquals("in 1 h", relativeLabel(now + 60 * min, now))
        assertEquals("in 2 h 5 min", relativeLabel(now + 125 * min, now))
    }

    @Test fun lineFormat() {
        assertEquals("Next · 14:00 Sprint review · in 25 min", nextMeetingLine("Sprint review", "14:00", 25 * min, 0L))
        assertEquals("Next · 14:00 Sprint review · now", nextMeetingLine("Sprint review", "14:00", -min, 0L))
    }

    @Test fun pickNextSkipsEndedAndKeepsInProgress() {
        val now = 100 * min
        val ended = Meeting(1, "ended", 0, 90 * min)
        val running = Meeting(2, "running", 90 * min, 130 * min)
        val later = Meeting(3, "later", 120 * min, 150 * min)
        assertEquals(2L, pickNext(listOf(later, ended, running), now)?.eventId)
        assertEquals(3L, pickNext(listOf(later, ended), now)?.eventId)
        assertNull(pickNext(listOf(ended), now))
    }
}
