package app.sakin.launcher.search

import app.sakin.launcher.items.Item
import app.sakin.launcher.items.ItemKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineTest {
    private val setting = SettingsTable.byId("wifi")!!

    private fun r(key: String, section: Section, score: Int, title: String = key, target: Target = Target.Web(key)) =
        SearchResult(key, section, title, null, score, target)

    // ---------------------------------------------------------------- matching

    @Test fun matchTiersAreOrdered() {
        assertEquals(Matching.PREFIX, Matching.tier("whatsapp business", "what"))
        assertEquals(Matching.WORD_START, Matching.tier("whatsapp business", "bus"))
        assertEquals(Matching.CONTAINS, Matching.tier("whatsapp business", "sapp"))
        assertEquals(Matching.INITIALS, Matching.tier("whatsapp business", "wb"))
        assertEquals(Matching.NONE, Matching.tier("whatsapp business", "zzz"))
        assertEquals(Matching.NONE, Matching.tier("whatsapp", ""))
        assertTrue(Matching.score(Matching.PREFIX) > Matching.score(Matching.WORD_START))
        assertTrue(Matching.score(Matching.WORD_START) > Matching.score(Matching.CONTAINS))
        assertTrue(Matching.score(Matching.CONTAINS) > Matching.score(Matching.INITIALS))
    }

    @Test fun normalizationFoldsArabicAndDigits() {
        assertEquals(Matching.norm("أحمد"), Matching.norm("احمد"))
        assertEquals(Matching.norm("مدرسة"), Matching.norm("مدرسه"))
        assertEquals("cafe", Matching.norm("Café"))
        assertEquals("room 12", Matching.norm("Room ١٢"))
        assertEquals("0100123", Matching.digitsOf("٠١٠٠-١٢٣"))
        assertEquals("201001234567", Matching.digitsOf("+20 100 123 4567"))
    }

    @Test fun arabicQueryFindsArabicName() {
        val key = Matching.norm("أحمد علي")
        assertEquals(Matching.PREFIX, Matching.tier(key, Matching.norm("احمد")))
        assertEquals(Matching.WORD_START, Matching.tier(key, Matching.norm("علي")))
    }

    // ---------------------------------------------------------------- assemble

    @Test fun bestEligibleResultIsTheTopHitAndLeavesItsSection() {
        val app = r("app:a", Section.APPS, 900)
        val out = SearchEngine.assemble("q", listOf(app, r("set", Section.SETTINGS, 700, target = Target.Setting(setting)), r("web", Section.WEB, 20)))
        assertEquals(app, out.top)
        assertFalse(out.sections.any { it.section == Section.APPS })
        assertEquals(listOf(Section.SETTINGS, Section.WEB), out.sections.map { it.section })
    }

    @Test fun anAnswerWinsAndHidesMaps() {
        val out = SearchEngine.assemble("2+2", listOf(
            r("app:a", Section.APPS, 900), r("answer", Section.ANSWER, 1000, target = Target.Answer("4")),
            r("maps", Section.PLACES, 10), r("web", Section.WEB, 20),
        ))
        assertEquals(Section.ANSWER, out.top!!.section)
        assertEquals(listOf(Section.APPS, Section.WEB), out.sections.map { it.section })
    }

    @Test fun mapsAndWebAreNeverTheTopHit() {
        val out = SearchEngine.assemble("q", listOf(r("maps", Section.PLACES, 990), r("web", Section.WEB, 990)))
        assertNull(out.top)
        assertEquals("web", out.go!!.key) // with no Top hit, Enter opens the web search row
    }

    @Test fun weakMatchesAreNotTopHits() {
        val out = SearchEngine.assemble("q", listOf(r("initials", Section.APPS, 300)))
        assertNull(out.top)
        assertEquals(1, out.sections.single().results.size)
    }

    @Test fun tieGoesToTheEarlierSection() {
        val a = r("app", Section.APPS, 800); val c = r("contact", Section.CONTACTS, 800)
        assertEquals(a, SearchEngine.assemble("q", listOf(c, a)).top)
    }

    @Test fun sectionsAreInDisplayOrderAndRowsBestFirst() {
        val out = SearchEngine.assemble("q", listOf(
            r("web", Section.WEB, 20), r("c2", Section.CONTACTS, 500), r("c1", Section.CONTACTS, 600),
            r("a", Section.APPS, 900), r("s", Section.SETTINGS, 450), r("i", Section.INBOX, 350), r("maps", Section.PLACES, 10),
        ))
        assertEquals(listOf(Section.CONTACTS, Section.INBOX, Section.SETTINGS, Section.PLACES, Section.WEB), out.sections.map { it.section })
        assertEquals(listOf("c1", "c2"), out.sections.first().results.map { it.key })
    }

    @Test fun capsApply() {
        val many = (1..9).map { r("c$it", Section.CONTACTS, 300 + it) }
        val out = SearchEngine.assemble("q", many)
        assertEquals(4, out.sections.single { it.section == Section.CONTACTS }.results.size)
        assertNull(out.top) // all below the Top hit threshold
    }

    @Test fun shortcutsStayRightAfterTheirApp() {
        val out = SearchEngine.assemble("q", listOf(
            r("app1", Section.APPS, 920), r("sc1", Section.APPS, 919), r("sc2", Section.APPS, 918), r("app2", Section.APPS, 910),
        ))
        // app1 is the Top hit; its shortcuts come before the next app.
        assertEquals("app1", out.top!!.key)
        assertEquals(listOf("sc1", "sc2", "app2"), out.sections.single().results.map { it.key })
    }

    @Test fun emptyInputGivesNothing() {
        assertNull(SearchEngine.assemble("", emptyList()).top)
        assertTrue(SearchEngine.assemble("", emptyList()).sections.isEmpty())
        assertNull(SearchEngine.assemble("", emptyList()).go)
    }

    // ---------------------------------------------------------------- engine

    private class Fake(val results: List<SearchResult> = emptyList(), val fail: Boolean = false) : SearchProvider {
        override suspend fun search(q: SearchQuery): List<SearchResult> {
            if (fail) error("boom")
            return results
        }
    }

    @Test fun aFailingProviderIsSkipped() = runBlocking {
        val engine = SearchEngine(listOf(Fake(fail = true), Fake(listOf(r("w", Section.WEB, 20)))))
        val out = engine.search("hi")
        assertEquals(listOf("w"), out.sections.flatMap { s -> s.results.map { it.key } })
    }

    @Test fun blankQueriesAreNotSearched() = runBlocking {
        var calls = 0
        val engine = SearchEngine(listOf(object : SearchProvider {
            override suspend fun search(q: SearchQuery): List<SearchResult> { calls++; return emptyList() }
        }))
        assertTrue(engine.search("   ").sections.isEmpty())
        assertEquals(0, calls)
    }

    @Test fun cancellingASearchCancelsEveryProvider() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val slow = object : SearchProvider {
            override suspend fun search(q: SearchQuery): List<SearchResult> {
                started.complete(Unit)
                try { delay(60_000) } finally { cancelled.complete(Unit) }
                return emptyList()
            }
        }
        val job = launch { SearchEngine(listOf(slow, Fake())).search("abc") }
        withTimeout(5_000) { started.await() }
        job.cancel()
        withTimeout(5_000) { cancelled.await() }
        assertTrue(job.isCancelled)
    }

    @Test fun providersSeeTheNormalizedQuery() = runBlocking {
        var seen: SearchQuery? = null
        SearchEngine(listOf(object : SearchProvider {
            override suspend fun search(q: SearchQuery): List<SearchResult> { seen = q; return emptyList() }
        })).search("  أحمد ٣  ")
        assertEquals("احمد 3", seen!!.norm); assertEquals("3", seen!!.digits); assertEquals("أحمد ٣", seen!!.raw)
    }

    // ---------------------------------------------------------------- providers

    private fun item(id: Long, text: String, kind: ItemKind = ItemKind.NOTE, doneAt: Long? = null, at: Long = id) =
        Item(id, kind, text, createdAt = at, doneAt = doneAt)

    @Test fun inboxMatchesNotesAndOpenTasksOnly() {
        val items = listOf(
            item(1, "Buy milk and eggs"), item(2, "Call the dentist", ItemKind.TASK),
            item(3, "milk run done", ItemKind.TASK, doneAt = 5), item(4, "Milkshake recipe"), item(5, "unrelated"),
        )
        val out = InboxProvider.rank(items, Matching.norm("milk"))
        assertEquals(listOf("inbox:4", "inbox:1"), out.map { it.key }) // prefix first, Done Task skipped
        assertEquals("Note", out.first().subtitle)
        assertTrue(out.all { it.section == Section.INBOX })
    }

    @Test fun inboxIsCappedAndNewestFirstOnTies() {
        val items = (1L..6L).map { item(it, "report $it") }
        assertEquals(listOf("inbox:6", "inbox:5", "inbox:4"), InboxProvider.rank(items, "report").map { it.key })
    }

    @Test fun inboxMatchesArabicAndUsesTheFirstLineAsTitle() {
        val out = InboxProvider.rank(listOf(item(1, "\nاشتري حليب\nوخبز", ItemKind.TASK)), Matching.norm("حليب"))
        assertEquals("اشتري حليب", out.single().title); assertEquals("Task", out.single().subtitle)
    }

    @Test fun inboxIgnoresInitialsOnly() {
        assertTrue(InboxProvider.rank(listOf(item(1, "buy milk eggs")), "bme").isEmpty())
    }

    @Test fun inboxNeedsTwoCharacters() = runBlocking {
        assertTrue(InboxProvider { listOf(item(1, "apple")) }.search(SearchQuery.of("a")).isEmpty())
        assertEquals(1, InboxProvider { listOf(item(1, "apple")) }.search(SearchQuery.of("ap")).size)
    }

    @Test fun answerProviderUsesTheRate() = runBlocking {
        val p = AnswerProvider { Rate(50.0, "2026-12-10") }
        assertEquals("5,000.00 EGP", p.search(SearchQuery.of("100 usd")).single().title)
        assertEquals("14", p.search(SearchQuery.of("2*7")).single().title)
        assertTrue(p.search(SearchQuery.of("1/0")).isEmpty())
        assertTrue(p.search(SearchQuery.of("hello")).isEmpty())
    }

    @Test fun webProviderListsGoogleThenClaude() = runBlocking {
        val both = WebProvider { true }.search(SearchQuery.of("hello there"))
        assertEquals(listOf("Search Google for “hello there”", "Ask Claude “hello there”"), both.sortedByDescending { it.score }.map { it.title })
        assertEquals(1, WebProvider { false }.search(SearchQuery.of("x")).size)
    }

    @Test fun placesIsOneRow() = runBlocking {
        val rows = PlacesProvider { true }.search(SearchQuery.of("pizza near me"))
        assertEquals(1, rows.size)
        assertTrue((rows.single().target as Target.Maps).canNavigate)
        assertFalse((PlacesProvider { false }.search(SearchQuery.of("pizza")).single().target as Target.Maps).canNavigate)
        assertTrue(PlacesProvider { true }.search(SearchQuery.of("p")).isEmpty())
    }

    // ---------------------------------------------------------------- settings

    @Test fun settingsTableIsBigAndComplete() {
        assertTrue(SettingsTable.entries.size >= 25)
        assertEquals(SettingsTable.entries.size, SettingsTable.entries.map { it.id }.toSet().size)
        val needed = listOf("Wi-Fi", "Bluetooth", "Mobile data", "Hotspot", "Battery", "Display", "Brightness", "Sound", "Do Not Disturb",
            "Notifications", "Apps", "Storage", "Location", "Security", "Privacy", "Accessibility", "Date & time", "Language",
            "Developer options", "About phone", "NFC", "Airplane mode", "VPN", "Default apps", "Sakin app info")
        needed.forEach { n -> assertNotNull("missing $n", SettingsTable.entries.firstOrNull { it.title == n }) }
        assertTrue(SettingsTable.entries.all { it.action.isNotBlank() && it.keywords.isNotEmpty() })
        assertTrue(SettingsTable.byId("sakin")!!.ownApp)
    }

    @Test fun settingsMatchEnglishAndArabic() {
        fun first(q: String) = SettingsTable.search(Matching.norm(q)).firstOrNull()?.first?.id
        assertEquals("wifi", first("wifi")); assertEquals("wifi", first("wi-fi")); assertEquals("wifi", first("واي فاي"))
        assertEquals("bluetooth", first("بلوتوث")); assertEquals("bluetooth", first("blue"))
        assertEquals("battery", first("بطارية")); assertEquals("battery", first("batt"))
        assertEquals("dnd", first("do not")); assertEquals("dnd", first("dnd"))
        assertEquals("airplane", first("طيران")); assertEquals("about", first("imei"))
        assertEquals("developer", first("adb")); assertEquals("language", first("لغة"))
        assertEquals("sakin", first("sakin"))
    }

    @Test fun settingsAreCappedAndNeedTwoCharacters() {
        assertTrue(SettingsTable.search(Matching.norm("s")).isEmpty())
        assertTrue(SettingsTable.search("a").size <= 3)
        assertTrue(SettingsTable.search("settings-that-do-not-exist").isEmpty())
        assertEquals(3, SettingsTable.search("app").size.coerceAtMost(3))
    }

    // ---------------------------------------------------------------- recents

    @Test fun recentsKeepFiveNewestWithoutDuplicates() {
        var list = emptyList<Recent>()
        (1..7).forEach { list = RecentStore.push(list, Recent("setting", "s$it", "S$it")) }
        assertEquals(listOf("s7", "s6", "s5", "s4", "s3"), list.map { it.key })
        list = RecentStore.push(list, Recent("setting", "s4", "S4 again"))
        assertEquals(listOf("s4", "s7", "s6", "s5", "s3"), list.map { it.key })
        assertEquals("S4 again", list.first().label)
        // Same key but another kind is a different result.
        assertEquals(5, RecentStore.push(list, Recent("app", "s4", "x")).size)
    }

    @Test fun recentsRoundTripAndSurviveGarbage() {
        val list = listOf(Recent("app", "a.b/.Main", "Café ☕ ساكن"), Recent("query", "pizza near me", "pizza near me"))
        assertEquals(list, RecentStore.decode(RecentStore.encode(list)))
        assertTrue(RecentStore.decode(null).isEmpty()); assertTrue(RecentStore.decode("").isEmpty())
        assertTrue(RecentStore.decode("junk without separators").isEmpty())
        assertEquals(1, RecentStore.decode("\u001Ejunk\u001Eapp\u001Fk\u001FLabel").size)
        // Separator characters in a label cannot break the format.
        val sneaky = Recent("query", "a", "b\u001Fc\u001Ed")
        assertEquals(Recent("query", "a", "bcd"), RecentStore.decode(RecentStore.encode(listOf(sneaky))).single())
    }
}

class SakinSettingsProviderTest {
    private fun hit(q: String) = kotlinx.coroutines.runBlocking { SakinSettingsProvider().search(SearchQuery.of(q)) }

    @org.junit.Test fun findsOnEnglishAndArabicWords() {
        for (q in listOf("settings", "sakin", "sett", "إعدادات", "اعدادات", "ساكن")) {
            val r = hit(q)
            org.junit.Assert.assertEquals("query $q", 1, r.size)
            org.junit.Assert.assertEquals(Target.SakinSettings, r.single().target)
            org.junit.Assert.assertEquals(Section.SETTINGS, r.single().section)
        }
    }

    @org.junit.Test fun ignoresUnrelatedAndShortQueries() {
        org.junit.Assert.assertTrue(hit("wifi").isEmpty())
        org.junit.Assert.assertTrue(hit("s").isEmpty())
    }

    @org.junit.Test fun outranksThePhonesSakinAppInfo() {
        val ours = hit("sakin").single().score
        val phone = kotlinx.coroutines.runBlocking { SettingsProvider().search(SearchQuery.of("sakin")) }.single().score
        org.junit.Assert.assertTrue(ours > phone)
    }
}
