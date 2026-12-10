package app.sakin.launcher.search

import app.sakin.launcher.items.Item
import app.sakin.launcher.items.ItemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFixesTest {
    private fun r(key: String, section: Section, score: Int, target: Target = Target.Web(key)) =
        SearchResult(key, section, key, null, score, target)

    private val contact = Target.Contact(1, "k", "Sara", null, "01001234567")

    // ---------------------------------------------------------------- recents: privacy

    private fun item(id: Long, text: String) = Item(id, ItemKind.NOTE, text, createdAt = id)

    @Test fun contactAndInboxRowsAreResolvedLiveAndHiddenWhenGone() {
        val c = Recent("contact", RecentStore.contactKey(7, "abc"), "")
        val i = Recent("inbox", "3", "")
        assertEquals("Sara", RecentStore.label(c, { null }, { if (it == "7|abc") "Sara" else null }))
        assertNull(RecentStore.label(c, { null }, { null }))                 // permission off, or contact deleted
        assertEquals("Buy milk", RecentStore.label(i, { id -> item(id, "\nBuy milk\nand eggs").takeIf { id == 3L } }, { null }))
        assertNull(RecentStore.label(i, { null }, { null }))                 // Item deleted
        assertNull(RecentStore.label(Recent("inbox", "x", ""), { item(1, "a") }, { null }))
    }

    @Test fun otherRecentsKeepTheirStoredLabel() {
        assertEquals("Wi-Fi", RecentStore.label(Recent("setting", "wifi", "Wi-Fi"), { null }, { null }))
        assertEquals("pizza", RecentStore.label(Recent("query", "pizza", "pizza"), { null }, { null }))
        assertNull(RecentStore.label(Recent("query", "pizza", ""), { null }, { null }))
    }

    @Test fun contactKeyRoundTrips() {
        assertEquals(7L to "0r1-2A", RecentStore.parseContact(RecentStore.contactKey(7, "0r1-2A")))
        assertEquals(7L to "a|b", RecentStore.parseContact("7|a|b"))
        assertNull(RecentStore.parseContact("nope")); assertNull(RecentStore.parseContact("|k")); assertNull(RecentStore.parseContact("7|"))
        assertNull(RecentStore.parseContact("x|k"))
    }

    @Test fun storedIdsCarryNoPersonalText() {
        val encoded = RecentStore.encode(listOf(Recent("contact", RecentStore.contactKey(7, "abc"), ""), Recent("inbox", "3", "")))
        assertFalse(encoded.contains("Sara")); assertFalse(encoded.contains("milk"))
        assertEquals(2, RecentStore.decode(encoded).size)
    }

    // ---------------------------------------------------------------- WhatsApp numbers

    private fun wa(n: String, sim: String? = null, net: String? = null, e164: (String, String) -> String? = { _, _ -> null }) =
        WhatsAppNumber.digits(n, sim, net, e164)

    @Test fun egyptianLocalMobileBecomesInternational() {
        assertEquals("201001234567", wa("01001234567"))
        assertEquals("201234567890", wa("01234567890"))
        assertEquals("201001234567", wa("0100 123 4567"))
        assertEquals("201001234567", wa("0100-123-4567"))
        assertEquals("201001234567", wa("(0100) 123-4567"))
        assertEquals("201001234567", wa("٠١٠٠١٢٣٤٥٦٧"))
    }

    @Test fun internationalFormsAreCleaned() {
        assertEquals("201001234567", wa("+20 100 123 4567"))
        assertEquals("201001234567", wa("+20-100-123-4567"))
        assertEquals("201001234567", wa("0020 100 123 4567"))
        assertEquals("14155550123", wa("+1 (415) 555-0123"))
    }

    @Test fun otherNationalNumbersUseTheCountryFormatterSimFirst() {
        val seen = mutableListOf<String>()
        val f: (String, String) -> String? = { n, iso -> seen += iso; if (iso == "SA") "+966501234567" else null }
        assertEquals("966501234567", wa("0501234567", sim = "sa", net = "eg", e164 = f))
        assertEquals(listOf("SA"), seen)
        seen.clear()
        assertEquals("966501234567", wa("0501234567", sim = "", net = "sa", e164 = f)) // network when the SIM has none
        assertEquals(listOf("SA"), seen)
        seen.clear()
        wa("0501234567", sim = null, net = null, e164 = f)
        assertEquals(listOf("EG"), seen)                                               // then Egypt
    }

    @Test fun neverBuildsALeadingZero() {
        assertNull(wa("0501234567"))        // no formatter result: still national, so no link
        assertNull(wa("012345"))
        assertNull(wa(""))
        assertNull(wa("abc"))
        assertNull(wa("+"))
        assertNull(wa("00"))
        assertEquals("5501234567", wa("5501234567"))
    }

    // ---------------------------------------------------------------- gesture

    private fun swipe(dxDp: Float, dyDp: Float, vxDpS: Float = 0f, vyDpS: Float = 0f, held: Boolean = false, d: Float = 2f) =
        SwipeGesture.classify(dxDp * d, dyDp * d, vxDpS * d, vyDpS * d, d, held)

    @Test fun aLongVerticalSwipeCounts() {
        assertEquals(SwipeGesture.Result.DOWN, swipe(10f, 80f))
        assertEquals(SwipeGesture.Result.UP, swipe(-10f, -80f))
        assertEquals(SwipeGesture.Result.NONE, swipe(0f, 71f))
        assertEquals(SwipeGesture.Result.DOWN, swipe(0f, 72f))
        assertEquals(SwipeGesture.Result.DOWN, swipe(0f, 72f, d = 3f)) // thresholds are dp, not px
    }

    @Test fun diagonalAndHorizontalDragsDoNot() {
        assertEquals(SwipeGesture.Result.NONE, swipe(60f, 80f))      // less than twice as vertical
        assertEquals(SwipeGesture.Result.DOWN, swipe(40f, 80f))      // exactly twice
        assertEquals(SwipeGesture.Result.NONE, swipe(100f, 20f))
        assertEquals(SwipeGesture.Result.NONE, swipe(200f, 100f))    // a page swipe with some drift
    }

    @Test fun aQuickFlickCountsWhenMostlyVertical() {
        assertEquals(SwipeGesture.Result.DOWN, swipe(2f, 30f, vyDpS = 1500f))
        assertEquals(SwipeGesture.Result.UP, swipe(0f, -30f, vyDpS = -1500f))
        assertEquals(SwipeGesture.Result.NONE, swipe(2f, 30f, vyDpS = 900f))                 // too slow
        assertEquals(SwipeGesture.Result.NONE, swipe(2f, 30f, vxDpS = 1000f, vyDpS = 1500f)) // not mostly vertical
        assertEquals(SwipeGesture.Result.NONE, swipe(2f, 10f, vyDpS = 3000f))                // too short to mean it
        assertEquals(SwipeGesture.Result.NONE, swipe(20f, 30f, vyDpS = 1500f))               // drifts sideways
        assertEquals(SwipeGesture.Result.NONE, swipe(0f, 30f, vyDpS = -1500f))               // ended going back up
    }

    @Test fun aLongPressDragNeverCounts() {
        assertEquals(SwipeGesture.Result.NONE, swipe(0f, 200f, held = true))
        assertEquals(SwipeGesture.Result.NONE, swipe(0f, 30f, vyDpS = 5000f, held = true))
    }

    // ---------------------------------------------------------------- phone numbers beat answers

    @Test fun phoneLikeQueries() {
        assertTrue(SearchEngine.phoneLike("01001234567")); assertTrue(SearchEngine.phoneLike("+20 100 123 4567"))
        assertTrue(SearchEngine.phoneLike("(0100) 123-4567")); assertTrue(SearchEngine.phoneLike("٠١٠٠١٢٣٤٥٦٧"))
        assertFalse(SearchEngine.phoneLike("12345")); assertFalse(SearchEngine.phoneLike("12*345678"))
        assertFalse(SearchEngine.phoneLike("call 01001234567")); assertFalse(SearchEngine.phoneLike("2 usd"))
    }

    @Test fun aMatchingContactOutranksAnAnswerForAPhoneNumber() {
        val answer = r("answer", Section.ANSWER, 1000, Target.Answer("5"))
        val sara = r("contact:1", Section.CONTACTS, 780, contact)
        val out = SearchEngine.assemble("01001234567", listOf(answer, sara))
        assertEquals(sara, out.top)
        assertTrue(out.sections.any { it.section == Section.ANSWER })
    }

    @Test fun anAnswerStillWinsWithoutAContactOrForNonPhones() {
        val answer = r("answer", Section.ANSWER, 1000, Target.Answer("5"))
        assertEquals(answer, SearchEngine.assemble("01001234567", listOf(answer)).top)
        val sara = r("contact:1", Section.CONTACTS, 780, contact)
        assertEquals(answer, SearchEngine.assemble("2+3", listOf(answer, sara)).top)
    }

    // ---------------------------------------------------------------- Arabic folding and settings

    @Test fun hamzaCarriersAndInvisibleMarksFold() {
        assertEquals(Matching.norm("مومن"), Matching.norm("مؤمن"))
        assertEquals(Matching.norm("رييس"), Matching.norm("رئيس"))
        assertEquals(Matching.norm("مسؤول"), Matching.norm("مسوول"))
        assertEquals(Matching.norm("محمد"), Matching.norm("‏محـمد‎"))
        assertEquals(Matching.norm("محمد"), Matching.norm("م؜حمد"))
        assertEquals(Matching.PREFIX, Matching.tier(Matching.norm("مؤسسة النور"), Matching.norm("مو")))
        assertEquals("ahmed", Matching.norm("Ahmed"))  // Latin is untouched
    }

    @Test fun notificationsSettingNeedsApi33() {
        val e = SettingsTable.byId("notifications")!!
        assertFalse(e.availableOn(32)); assertTrue(e.availableOn(33)); assertTrue(e.availableOn(36))
        assertTrue(SettingsTable.entries.filter { it.id != "notifications" }.all { it.availableOn(31) })
    }
}
