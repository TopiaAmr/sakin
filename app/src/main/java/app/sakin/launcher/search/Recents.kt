package app.sakin.launcher.search

import android.content.SharedPreferences

/**
 * A result that was launched, kept to show under "Recent". [kind] says how to reopen it: "app" (key: component),
 * "setting" (id), "contact" ("id|lookupKey"), "inbox" (Item id) or "query" (key: the text to search again).
 */
data class Recent(val kind: String, val key: String, val label: String)

/** The last [MAX] launched results, newest first, in SharedPreferences. The list codec is pure and tested. */
class RecentStore(private val prefs: SharedPreferences) {
    fun load(): List<Recent> = decode(prefs.getString(KEY, null))
    fun add(r: Recent) { prefs.edit().putString(KEY, encode(push(load(), r))).apply() }
    fun clear() { prefs.edit().remove(KEY).apply() }

    companion object {
        const val MAX = 5
        private const val KEY = "search_recents"
        private const val FIELD = '\u001F'
        private const val RECORD = '\u001E'

        /** [r] first, any earlier copy of it dropped, at most [MAX] kept. */
        fun push(list: List<Recent>, r: Recent): List<Recent> =
            (listOf(r) + list.filterNot { it.kind == r.kind && it.key == r.key }).take(MAX)

        fun encode(list: List<Recent>): String = list.joinToString(RECORD.toString()) {
            listOf(it.kind, it.key, it.label).joinToString(FIELD.toString()) { f -> f.filter { c -> c != FIELD && c != RECORD } }
        }

        fun decode(s: String?): List<Recent> =
            if (s.isNullOrEmpty()) emptyList()
            else s.split(RECORD).mapNotNull {
                val f = it.split(FIELD)
                if (f.size == 3 && f[0].isNotEmpty()) Recent(f[0], f[1], f[2]) else null
            }.take(MAX)
    }
}
