package app.sakin.launcher.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/**
 * Asks every provider at once (on the default dispatcher) and merges the answers. Cancelling the caller (the next
 * keystroke) cancels all providers. A provider that throws is skipped, so one bad source never empties the panel.
 */
class SearchEngine(private val providers: List<SearchProvider>) {

    suspend fun search(text: String): SearchOutput = coroutineScope {
        val q = SearchQuery.of(text)
        if (q.isEmpty) return@coroutineScope SearchOutput(q.raw, null, emptyList())
        val all = providers.map { p ->
            async(Dispatchers.Default) {
                try { p.search(q) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }
        }.awaitAll().flatten()
        assemble(q.raw, all)
    }

    companion object {
        /** Rows kept per section. */
        val CAPS = mapOf(Section.APPS to 10, Section.CONTACTS to 4, Section.INBOX to 3, Section.SETTINGS to 3,
            Section.ANSWER to 1, Section.PLACES to 1, Section.WEB to 2)

        /** Lowest score that may be the Top hit: an initials-only match is never one. */
        const val TOP_MIN = 400

        /**
         * Six or more digits, mostly digits, and nothing but phone punctuation (+ - ( ) .) besides them:
         * "+20 100 123 4567" is a phone number, "12*345678" is a sum.
         */
        fun phoneLike(query: String): Boolean {
            val t = query.filterNot { it.isWhitespace() }
            val digits = Matching.digitsOf(t).length
            val others = t.filterNot { Matching.digitsOf(it.toString()).isNotEmpty() }
            return digits >= 6 && digits * 10 >= t.length * 7 && others.all { it in "+-()." }
        }

        /**
         * Pure: picks the Top hit (the best eligible score; on a tie the earlier section in [Section.DISPLAY] wins),
         * takes it out of its section, orders rows by score and sections as displayed, and applies the caps.
         * An Answer as Top hit hides Maps: "2+2" is not a place.
         */
        fun assemble(query: String, all: List<SearchResult>): SearchOutput {
            // Typing a phone number: a contact that has it beats any "answer" the digits happen to make.
            val phone = phoneLike(query) && all.any { it.target is Target.Contact }
            val top = all.filter { it.section.canBeTopHit && it.score >= TOP_MIN && !(phone && it.section == Section.ANSWER) }
                .maxWithOrNull(compareBy<SearchResult> { it.score }.thenBy { -it.section.ordinal })
            val sections = Section.DISPLAY.mapNotNull { s ->
                if (top?.section == Section.ANSWER && s == Section.PLACES) return@mapNotNull null
                val rows = all.filter { it.section == s && it !== top }
                    .sortedByDescending { it.score }.take(CAPS.getValue(s))
                if (rows.isEmpty()) null else SectionResults(s, rows)
            }
            return SearchOutput(query, top, sections)
        }
    }
}
