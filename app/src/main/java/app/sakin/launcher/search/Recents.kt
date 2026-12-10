package app.sakin.launcher.search

import android.content.Context
import android.content.SharedPreferences
import app.sakin.launcher.items.Item

/**
 * A result that was launched, kept to show under "Recent". [kind] says how to reopen it: "app" (key: component),
 * "setting" (id), "contact" ("id|lookupKey"), "inbox" (Item id) or "query" (key: the text to search again; only web and
 * Maps queries, never an Ask Claude prompt).
 *
 * Private data is not copied here: a contact and an Inbox Item are stored as ids only ([label] is empty) and their
 * name or text is looked up live when shown. The file is excluded from backup and device transfer.
 */
data class Recent(val kind: String, val key: String, val label: String)

/** The last [MAX] launched results, newest first, in their own prefs file. The list codec is pure and tested. */
class RecentStore(private val prefs: SharedPreferences) {
    fun load(): List<Recent> = decode(prefs.getString(KEY, null))
    fun add(r: Recent) { prefs.edit().putString(KEY, encode(push(load(), r))).apply() }
    fun clear() { prefs.edit().remove(KEY).apply() }

    companion object {
        const val MAX = 5
        const val FILE = "search_recents"
        private const val KEY = "search_recents"

        fun open(context: Context): RecentStore {
            // An earlier build kept the list in the general settings file (which is backed up): remove it there.
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).let { old ->
                if (old.contains(KEY)) old.edit().remove(KEY).apply()
            }
            return RecentStore(context.getSharedPreferences(FILE, Context.MODE_PRIVATE))
        }

        fun contactKey(id: Long, lookupKey: String) = "$id|$lookupKey"

        fun parseContact(key: String): Pair<Long, String>? {
            val i = key.indexOf('|')
            if (i <= 0 || i == key.length - 1) return null
            return key.substring(0, i).toLongOrNull()?.let { it to key.substring(i + 1) }
        }

        /** The first non-empty line of an Item's text. */
        fun titleOf(item: Item): String =
            item.text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: item.text.trim()

        /**
         * What to show for [r], or null to hide the row: a contact's name or an Item's text looked up now
         * (null when contacts are not allowed, the contact is gone or the Item was deleted); the stored label otherwise.
         */
        fun label(r: Recent, item: (Long) -> Item?, contactName: (String) -> String?): String? = when (r.kind) {
            "contact" -> contactName(r.key)
            "inbox" -> r.key.toLongOrNull()?.let(item)?.let(::titleOf)?.take(120)
            else -> r.label.ifEmpty { null }
        }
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
