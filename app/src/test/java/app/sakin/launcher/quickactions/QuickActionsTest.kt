package app.sakin.launcher.quickactions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickActionsTest {
    @Test fun neverEditedGivesDefaults() = assertEquals(QuickAction.DEFAULT, parseQuickActions(null))

    @Test fun roundTripKeepsOrder() {
        val set = listOf(QuickAction.FLASHLIGHT, QuickAction.SCAN_QR, QuickAction.HOTSPOT)
        assertEquals(set, parseQuickActions(serializeQuickActions(set)))
    }

    @Test fun emptyStaysEmpty() = assertEquals(emptyList<QuickAction>(), parseQuickActions(serializeQuickActions(emptyList())))

    @Test fun unknownDroppedDuplicatesRemovedCappedAtFive() {
        val saved = "scan_qr,bogus,scan_qr,pomodoro,teams,flashlight,hotspot,outlook_email"
        assertEquals(
            listOf(QuickAction.SCAN_QR, QuickAction.POMODORO, QuickAction.TEAMS, QuickAction.FLASHLIGHT, QuickAction.HOTSPOT),
            parseQuickActions(saved)
        )
    }

    @Test fun webLinks() {
        assertTrue(isWebLink("https://example.com/a?b=1"))
        assertTrue(isWebLink(" HTTP://example.com "))
        assertFalse(isWebLink("WIFI:S:home;T:WPA;P:secret;;"))
        assertFalse(isWebLink("see https://example.com"))
    }
}
