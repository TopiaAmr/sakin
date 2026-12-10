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

    @Test fun pickNextSkipsEnded() {
        val now = 100 * min
        val ended = Meeting(1, "ended", 0, 90 * min)
        val later = Meeting(3, "later", 120 * min, 150 * min)
        assertEquals(3L, pickNext(listOf(later, ended), now)?.eventId)
        assertNull(pickNext(listOf(ended), now))
    }

    @Test fun freshOrShortInProgressWins() {
        val now = 100 * min
        val fresh = Meeting(1, "fresh long", 90 * min, 400 * min) // started 10 min ago
        val short = Meeting(2, "short", 60 * min, 120 * min)      // 60 min long, started 40 ago
        val later = Meeting(3, "later", 130 * min, 150 * min)
        assertEquals(1L, pickNext(listOf(later, fresh), now)?.eventId)
        assertEquals(2L, pickNext(listOf(later, short), now)?.eventId)
    }

    @Test fun oldLongInProgressYieldsToUpcoming() {
        val now = 300 * min
        val block = Meeting(1, "focus block", 0, 480 * min)
        val later = Meeting(3, "later", 330 * min, 360 * min)
        assertEquals(3L, pickNext(listOf(block, later), now)?.eventId)
        assertEquals(1L, pickNext(listOf(block), now)?.eventId) // nothing else coming
    }

    @Test fun canceledTitles() {
        assertTrue(isCanceledTitle("Canceled: Sprint review"))
        assertTrue(isCanceledTitle("  cancelled: Sprint review"))
        assertFalse(isCanceledTitle("Sprint review canceled"))
    }

    @Test fun safeLinksUnwrapped() {
        val wrapped = "https://eur01.safelinks.protection.outlook.com/?url=https%3A%2F%2Fteams.microsoft.com%2Fl%2Fmeetup-join%2F19%253ameeting_x%2F0%3Fcontext%3D1&data=05%7C01&sdata=abc"
        assertEquals("https://teams.microsoft.com/l/meetup-join/19%3ameeting_x/0?context=1", findJoinLink("Join $wrapped"))
    }

    @Test fun googleRedirectUnwrapped() {
        val wrapped = "https://www.google.com/url?q=https%3A%2F%2Fzoom.us%2Fj%2F123456%3Fpwd%3Dab&sa=D"
        assertEquals("https://zoom.us/j/123456?pwd=ab", findJoinLink(wrapped))
    }

    @Test fun redirectToNonMeetingIgnored() {
        assertNull(findJoinLink("https://www.google.com/url?q=https%3A%2F%2Fexample.com%2F&sa=D"))
    }

    @Test fun teamsPaths() {
        assertTrue(isJoinUrl("https://teams.microsoft.com/l/meetup-join/19%3a/0"))
        assertTrue(isJoinUrl("https://teams.microsoft.com/meet/123456"))
        assertTrue(isJoinUrl("https://teams.microsoft.com/l/meet/123"))
        assertTrue(isJoinUrl("https://teams.cloud.microsoft/meet/123"))
        assertTrue(isJoinUrl("https://teams.live.com/meet/9"))
        assertFalse(isJoinUrl("https://teams.microsoft.com/"))
        assertFalse(isJoinUrl("https://teams.microsoft.com/l/channel/abc"))
        assertFalse(isJoinUrl("https://dialin.teams.microsoft.com/abc/meet/1"))
        assertFalse(isJoinUrl("https://teams.microsoft.com/meet/123/meetingOptions"))
        assertFalse(isJoinUrl("https://teams.microsoft.com/meetingOptions/?organizerId=1"))
    }

    @Test fun zoomPaths() {
        assertTrue(isJoinUrl("https://us02web.zoom.us/j/123"))
        assertTrue(isJoinUrl("https://zoom.us/my/someone"))
        assertTrue(isJoinUrl("https://company.zoom.com/j/123"))
        assertTrue(isJoinUrl("https://zoomgov.com/j/123"))
        assertFalse(isJoinUrl("https://zoom.us/"))
        assertFalse(isJoinUrl("https://zoom.us/pricing"))
        assertFalse(isJoinUrl("https://zoom.us/download"))
    }

    @Test fun meetCode() {
        assertTrue(isJoinUrl("https://meet.google.com/abc-defg-hij"))
        assertTrue(isJoinUrl("https://meet.google.com/abc-defg-hij?authuser=0"))
        assertFalse(isJoinUrl("https://meet.google.com/"))
        assertFalse(isJoinUrl("https://meet.google.com/landing"))
        assertFalse(isJoinUrl("https://meet.google.com/abcd-efgh-ijk"))
    }

    @Test fun prefersMostJoinLike() {
        val text = "Options https://teams.microsoft.com/meet/123 or https://teams.microsoft.com/l/meetup-join/19%3a/0"
        assertEquals("https://teams.microsoft.com/l/meetup-join/19%3a/0", findJoinLink(text))
    }
}
