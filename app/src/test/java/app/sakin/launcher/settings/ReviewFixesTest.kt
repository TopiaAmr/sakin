package app.sakin.launcher.settings

import app.sakin.launcher.ambient.SkyStyle
import app.sakin.launcher.ambient.isLatinScript
import app.sakin.launcher.ambient.previewTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFixesTest {
    private val total = ModelSpec.SIZE

    @Test fun homeIsLookedUpInTheCurrentList() {
        val withExpenses = listOf(Page.EXPENSES, Page.INBOX, Page.HOME, Page.FEED)
        val without = listOf(Page.INBOX, Page.HOME, Page.FEED)
        // Index 2 was Home when the gesture block was created; after Expenses goes off it is the Feed.
        assertTrue(Pages.isHome(withExpenses, 2))
        assertFalse(Pages.isHome(without, 2))
        assertTrue(Pages.isHome(without, 1))
        assertFalse(Pages.isHome(without, 9))
    }

    @Test fun pagerStaysOnItsPageWhenTheListChanges() {
        val a = listOf(Page.EXPENSES, Page.INBOX, Page.HOME, Page.FEED)
        val b = listOf(Page.INBOX, Page.HOME, Page.FEED)
        assertEquals(1, Pages.retarget(a, b, 2))      // Home stays Home
        assertEquals(2, Pages.retarget(a, b, 3))      // Feed stays Feed
        assertEquals(1, Pages.retarget(a, b, 0))      // the removed page falls back to Home
        assertEquals(2, Pages.retarget(b, a, 1))
    }

    @Test fun cursiveOnlyForLatinNames() {
        assertTrue(isLatinScript("Hello"))
        assertTrue(isLatinScript("World 2"))
        assertFalse(isLatinScript("مرحبا"))
        assertFalse(isLatinScript("Hello مرحبا"))
    }

    @Test fun previewTileStaysInsideTheFinishedPicture() {
        for (style in listOf(SkyStyle.CONSTELLATIONS, SkyStyle.STARS_WORDS)) {
            val cycle = if (style == SkyStyle.CONSTELLATIONS) 17f else 18.5f
            val start = if (style == SkyStyle.CONSTELLATIONS) 8f else 9f
            var t = 0f
            while (t < 100f) {
                val u = previewTime(style, t).let { it - Math.floor((it / cycle).toDouble()).toFloat() * cycle }
                assertTrue("$style $t -> $u", u >= start - 0.001f && u <= start + 3.001f)
                t += 0.37f
            }
        }
        assertEquals(12.3f, previewTime(SkyStyle.AURORA, 12.3f), 0f) // other styles are untouched
    }

    @Test fun retryingIsOnlineWaitingIsOffline() {
        val d = ModelState.Downloading(10, total)
        assertEquals(ModelState.Downloading(10, total, waiting = true), ModelReducer.reduce(d, ModelEvent.Waiting(online = false)))
        assertEquals(ModelState.Downloading(10, total, retrying = true), ModelReducer.reduce(d, ModelEvent.Waiting(online = true)))
        // progress clears both
        assertEquals(ModelState.Downloading(20, total), ModelReducer.reduce(ModelReducer.reduce(d, ModelEvent.Waiting(true)), ModelEvent.Progress(20)))
    }

    @Test fun freeSpaceErrorRemembersHowMuchIsNeeded() {
        val f = ModelReducer.reduce(ModelState.NotInstalled.let { ModelReducer.reduce(it, ModelEvent.Start(0)) }, ModelEvent.Error("no room", 5L))
        assertEquals(ModelState.Failed("no room", 5L), f)
    }

    @Test fun pinnedUrlAndResumeTrim() {
        assertTrue(ModelSpec.URL.contains("/resolve/${ModelSpec.COMMIT}/"))
        assertFalse(ModelSpec.URL.contains("/resolve/main/"))
        assertEquals(40, ModelSpec.COMMIT.length)
        assertEquals(4L * 1024 * 1024, ModelSpec.RESUME_TRIM)
        assertEquals(10, ModelSpec.MAX_STALLS)
    }
}
