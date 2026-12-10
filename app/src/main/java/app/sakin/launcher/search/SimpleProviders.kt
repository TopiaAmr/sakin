package app.sakin.launcher.search

import app.sakin.launcher.items.Item

// Providers that need no android.* classes beyond what the caller passes in, so they run on the plain JVM in tests.

/** A calculation or conversion. Always the best match when the query is one. */
class AnswerProvider(private val rate: () -> Rate) : SearchProvider {
    override suspend fun search(q: SearchQuery): List<SearchResult> {
        val a = Answers.of(q.raw, rate()) ?: return emptyList()
        return listOf(SearchResult("answer", Section.ANSWER, a.title, a.subtitle, 1000, Target.Answer(a.copy)))
    }
}

/** One "Search Maps for ..." row (no location permission needed); Directions is offered when Google Maps is installed. */
class PlacesProvider(private val mapsInstalled: () -> Boolean) : SearchProvider {
    override suspend fun search(q: SearchQuery): List<SearchResult> {
        if (q.norm.length < 2) return emptyList()
        return listOf(
            SearchResult("maps", Section.PLACES, "Search Maps for “${q.raw}”", null, 10, Target.Maps(q.raw, mapsInstalled()))
        )
    }
}

/** Notes and open Tasks whose text matches, newest first among equals. Done Tasks are not searched. */
class InboxProvider(private val items: () -> List<Item>) : SearchProvider {
    override suspend fun search(q: SearchQuery): List<SearchResult> {
        if (q.norm.length < 2) return emptyList()
        return rank(items(), q.norm)
    }

    companion object {
        fun rank(items: List<Item>, q: String, max: Int = 3): List<SearchResult> =
            items.asSequence().filter { !it.isDone }
                .mapNotNull { item ->
                    // Initials of a long note mean nothing, so only prefix, word start and contains count.
                    val tier = Matching.tier(Matching.norm(item.text), q).let { if (it == Matching.INITIALS) 0 else it }
                    if (tier == 0) null else item to Matching.score(tier) - 150
                }
                .sortedWith(compareByDescending<Pair<Item, Int>> { it.second }.thenByDescending { it.first.createdAt })
                .take(max)
                .map { (item, score) ->
                    SearchResult("inbox:${item.id}", Section.INBOX, RecentStore.titleOf(item).take(120), if (item.isTask) "Task" else "Note",
                        score, Target.Inbox(item.id))
                }.toList()
    }
}

/** About 28 phone settings, matched on English and Arabic words. */
class SettingsProvider : SearchProvider {
    override suspend fun search(q: SearchQuery): List<SearchResult> =
        SettingsTable.search(q.norm).map { (e, score) ->
            SearchResult("setting:${e.id}", Section.SETTINGS, e.title, "Settings", score, Target.Setting(e))
        }
}

/** One "Sakin settings" row for "settings", "sakin", "إعدادات" and the like; it opens Sakin's own Settings page. */
class SakinSettingsProvider : SearchProvider {
    override suspend fun search(q: SearchQuery): List<SearchResult> {
        val score = ENTRY.score(q.norm)
        // Above the phone's own settings, so "settings" and "sakin" put this first.
        return if (score == 0) emptyList()
        else listOf(SearchResult("sakin_settings", Section.SETTINGS, "Sakin settings", "Sakin", score + 50, Target.SakinSettings))
    }

    private companion object {
        /** Only used to score the query; it is never launched. */
        val ENTRY = SettingEntry("sakin_settings", "Sakin settings",
            listOf("settings", "setting", "preferences", "options", "sakin", "اعدادات", "إعدادات", "الاعدادات", "الإعدادات", "اعدادات ساكن", "ساكن"), action = "")
    }
}

/** Always last: search Google, and hand the text to Claude (only when the Claude app is installed). */
class WebProvider(private val claudeInstalled: () -> Boolean) : SearchProvider {
    override suspend fun search(q: SearchQuery): List<SearchResult> = buildList {
        add(SearchResult("web", Section.WEB, "Search Google for “${q.raw}”", null, 20, Target.Web(q.raw)))
        if (claudeInstalled()) add(SearchResult("claude", Section.WEB, "Ask Claude “${q.raw}”", null, 10, Target.Claude(q.raw)))
    }
}
