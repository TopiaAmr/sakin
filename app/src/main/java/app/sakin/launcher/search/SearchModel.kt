package app.sakin.launcher.search

import app.sakin.launcher.apps.AppEntry

/** The groups of results, in the order the panel shows them ([DISPLAY]). */
enum class Section(val label: String) {
    ANSWER("Answer"), APPS("Apps"), CONTACTS("Contacts"), INBOX("Inbox"), SETTINGS("Settings"), PLACES("Maps"), WEB("Search the web");

    /** Only real matches can be the Top hit; the generic Maps and web rows never are. */
    val canBeTopHit get() = this != PLACES && this != WEB

    companion object { val DISPLAY = entries.toList() }
}

/** What happens when a result is opened. Holds data only; [SearchActions] does the launching. */
sealed interface Target {
    data class App(val app: AppEntry) : Target
    data class Shortcut(val app: AppEntry, val shortcutId: String) : Target
    data class Contact(val id: Long, val lookupKey: String, val name: String, val photoUri: String?, val number: String?) : Target
    data class Maps(val query: String, val canNavigate: Boolean) : Target
    /** [copy] is what a tap puts on the clipboard. */
    data class Answer(val copy: String) : Target
    data class Inbox(val itemId: Long) : Target
    data class Setting(val entry: SettingEntry) : Target
    data class Web(val query: String) : Target
    data class Claude(val query: String) : Target
    /** The "Sakin settings" row: opens Sakin's own Settings page. */
    data object SakinSettings : Target
    /** The row that asks for the Contacts permission. */
    data object GrantContacts : Target
}

/**
 * One row. [score] ranks across sections (0..1000): the best eligible one becomes the Top hit. Scores are multiples of 10
 * so a provider can slot a follow-up row (an app's shortcut) just after its parent with `score - 1`.
 */
data class SearchResult(
    val key: String,
    val section: Section,
    val title: String,
    val subtitle: String?,
    val score: Int,
    val target: Target,
)

/** The text typed, plus the forms providers match against. Built once per query. */
data class SearchQuery(val raw: String, val norm: String, val digits: String) {
    val isEmpty get() = norm.isEmpty()

    companion object {
        fun of(text: String): SearchQuery {
            val raw = text.trim()
            return SearchQuery(raw, Matching.norm(raw), Matching.digitsOf(raw))
        }
    }
}

/** A source of results. Runs off the main thread and must stay cancellable (use suspending I/O or `ensureActive`). */
interface SearchProvider {
    suspend fun search(q: SearchQuery): List<SearchResult>
}

data class SectionResults(val section: Section, val results: List<SearchResult>)

data class SearchOutput(val query: String, val top: SearchResult?, val sections: List<SectionResults>) {
    /** What Enter / Go opens: the Top hit, else the web search row; never the permission row. */
    val go: SearchResult?
        get() = top ?: sections.firstOrNull { it.section == Section.WEB }?.results?.firstOrNull()
}
