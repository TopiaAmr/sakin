package app.sakin.launcher.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleTapTrackerTest {
    private fun tracker() = DoubleTapTracker(timeoutMs = 300, minGapMs = 40, slopPx = 100f)

    @Test fun twoQuickTapsClose_toggle() {
        val t = tracker()
        assertFalse(t.onTap(0, 50, 10f, 10f))
        assertTrue(t.onTap(150, 200, 30f, 20f))
    }

    @Test fun slowSecondTap_isANewFirstTap() {
        val t = tracker()
        assertFalse(t.onTap(0, 50, 0f, 0f))
        assertFalse(t.onTap(500, 550, 0f, 0f))
        assertTrue(t.onTap(600, 650, 0f, 0f))
    }

    @Test fun farApart_doesNotCount() {
        val t = tracker()
        assertFalse(t.onTap(0, 50, 0f, 0f))
        assertFalse(t.onTap(150, 200, 400f, 0f))
    }

    @Test fun tooFast_doesNotCount() {
        val t = tracker()
        assertFalse(t.onTap(0, 50, 0f, 0f))
        assertFalse(t.onTap(60, 80, 0f, 0f))
    }

    @Test fun tripleTap_togglesOnceThenStartsOver() {
        val t = tracker()
        assertFalse(t.onTap(0, 50, 0f, 0f))
        assertTrue(t.onTap(100, 150, 0f, 0f))
        assertFalse(t.onTap(200, 250, 0f, 0f))
    }

    @Test fun reset_betweenTaps_breaksThePair() {
        val t = tracker()
        assertFalse(t.onTap(0, 50, 0f, 0f))
        t.reset() // a consumed press (a button tap) happened in between
        assertFalse(t.onTap(150, 200, 0f, 0f))
    }
}
