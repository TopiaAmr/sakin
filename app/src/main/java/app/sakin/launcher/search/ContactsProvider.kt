package app.sakin.launcher.search

import android.content.Context
import android.provider.ContactsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Contacts, matched by name (Latin and Arabic, normalized) and by phone digits. Needs READ_CONTACTS; without it the
 * only result is the row that asks for it (unless the owner dismissed that for good). Contacts are read once off the
 * main thread and kept in memory for a minute, so typing never touches the content provider. Nothing leaves the phone.
 */
class ContactsProvider(
    private val context: Context,
    private val granted: () -> Boolean,
    private val askDismissed: () -> Boolean,
) : SearchProvider {

    private class Entry(
        val id: Long, val lookupKey: String, val name: String, val nameKey: String, val photoUri: String?,
        val numbers: List<String>, val digits: List<String>,
    )

    @Volatile private var cache: List<Entry>? = null
    @Volatile private var cachedAt = 0L

    /** Reads the contacts now so the first query is instant. */
    suspend fun warm() { if (granted()) load() }

    override suspend fun search(q: SearchQuery): List<SearchResult> {
        if (!granted()) {
            if (askDismissed()) return emptyList()
            return listOf(SearchResult("grant_contacts", Section.CONTACTS, "Show contacts in search (stays on the phone) →", null, 0, Target.GrantContacts))
        }
        val phoneQuery = q.digits.length >= 3 && q.raw.none { it.isLetter() }
        val hits = load().mapNotNull { e ->
            var score = Matching.score(Matching.tier(e.nameKey, q.norm)) - 30
            var number: String? = null
            if (score < 0) score = 0
            if (phoneQuery) {
                val core = q.digits.trimStart('0').ifEmpty { q.digits }
                val i = e.digits.indexOfFirst { it.contains(core) }
                if (i >= 0) { number = e.numbers[i]; score = maxOf(score, if (e.digits[i].endsWith(core)) 780 else 650) }
            }
            if (score == 0) null else Triple(e, score, number ?: e.numbers.firstOrNull())
        }.sortedWith(compareByDescending<Triple<Entry, Int, String?>> { it.second }.thenBy { it.first.name.lowercase() }).take(4)
        return hits.map { (e, score, number) ->
            SearchResult("contact:${e.id}", Section.CONTACTS, e.name, number, score,
                Target.Contact(e.id, e.lookupKey, e.name, e.photoUri, number))
        }
    }

    private suspend fun load(): List<Entry> {
        cache?.let { if (System.currentTimeMillis() - cachedAt < TTL_MS) return it }
        return withContext(Dispatchers.IO) { read() }.also { cache = it; cachedAt = System.currentTimeMillis() }
    }

    private fun read(): List<Entry> {
        val cr = context.contentResolver
        val numbers = HashMap<Long, MutableList<String>>()
        try {
            cr.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(1)?.trim().orEmpty()
                    if (n.isNotEmpty()) numbers.getOrPut(c.getLong(0)) { ArrayList(2) }.let { if (n !in it) it += n }
                }
            }
            val out = ArrayList<Entry>()
            cr.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(2)?.trim().orEmpty()
                    val key = c.getString(1) ?: continue
                    if (name.isEmpty()) continue
                    val nums = numbers[c.getLong(0)].orEmpty()
                    out += Entry(c.getLong(0), key, name, Matching.norm(name), c.getString(3), nums, nums.map(Matching::digitsOf))
                }
            }
            return out
        } catch (_: SecurityException) {
            return emptyList()
        }
    }

    private companion object { const val TTL_MS = 60_000L }
}
