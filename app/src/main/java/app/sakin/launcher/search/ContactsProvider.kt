package app.sakin.launcher.search

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import app.sakin.launcher.settings.SakinSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * Contacts, matched by name (Latin and Arabic, normalized) and by phone digits. Needs READ_CONTACTS; without it the
 * only result is the row that asks for it (unless the owner dismissed that for good).
 *
 * One instance for the whole app ([get]). Contacts are read once, off the main thread, and kept in memory until a
 * [ContentObserver] reports a change (or the permission changes), so typing never touches the content provider and the
 * address book is never read twice at once. Nothing is stored or sent anywhere.
 */
class ContactsProvider private constructor(context: Context) : SearchProvider {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val granted: Boolean get() =
        app.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    private val askDismissed: Boolean get() = prefs.getBoolean(PREF_DISMISSED, false)
    /** Settings > Search > Contacts in Search: off hides contacts (and the ask for the permission) even when granted. */
    private val enabled: Boolean get() = SakinSettings.get(app).value.contactsInSearch

    private class Entry(
        val id: Long, val lookupKey: String, val name: String, val nameKey: String, val photoUri: String?,
        val numbers: List<String>, val digits: List<String>,
    )

    @Volatile private var cache: List<Entry>? = null
    /** Bumped by every invalidation, so a read that raced with one is not cached. */
    @Volatile private var generation = 0
    @Volatile private var lastGranted: Boolean? = null
    private val loading = Mutex()

    init {
        // Contacts changed anywhere (sync, edit, delete): forget what we hold.
        runCatching {
            app.contentResolver.registerContentObserver(
                ContactsContract.Contacts.CONTENT_URI, true,
                object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(selfChange: Boolean) = invalidate() }
            )
        }
    }

    fun invalidate() { generation++; cache = null }

    /** The permission came or went since last time: drop the cache either way. */
    private fun syncPermission(): Boolean {
        val g = granted
        if (lastGranted != g) { lastGranted = g; invalidate() }
        return g
    }

    /** Reads the contacts now so the first query is instant. Never throws. */
    suspend fun warm() {
        try { if (enabled && syncPermission()) load() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    /** The name of a contact from a Recent's `id|lookupKey`, or null if it is gone or contacts are not allowed. */
    suspend fun nameOf(contactKey: String): String? {
        val (id, lookup) = RecentStore.parseContact(contactKey) ?: return null
        if (!enabled || !syncPermission()) return null
        return try { load().firstOrNull { it.id == id && it.lookupKey == lookup }?.name } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    override suspend fun search(q: SearchQuery): List<SearchResult> {
        if (!enabled) return emptyList()
        if (!syncPermission()) {
            if (askDismissed) return emptyList()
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

    /** One reader at a time: a second caller waits and then finds the first one's result. */
    private suspend fun load(): List<Entry> {
        cache?.let { return it }
        return loading.withLock {
            cache?.let { return it }
            val gen = generation
            val read = withContext(Dispatchers.IO) { read(this) }
            if (gen == generation) cache = read
            read
        }
    }

    private fun read(scope: CoroutineScope): List<Entry> {
        val cr = app.contentResolver
        val numbers = HashMap<Long, MutableList<String>>()
        try {
            cr.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    scope.ensureActive()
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
                    scope.ensureActive()
                    val name = c.getString(2)?.trim().orEmpty()
                    val key = c.getString(1) ?: continue
                    if (name.isEmpty()) continue
                    val nums = numbers[c.getLong(0)].orEmpty()
                    out += Entry(c.getLong(0), key, name, Matching.norm(name), c.getString(3), nums, nums.map(Matching::digitsOf))
                }
            }
            return out
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { // SecurityException if the permission went away mid-read, anything odd from a sync adapter
            return emptyList()
        }
    }

    companion object {
        private const val PREF_DISMISSED = "search_contacts_dismissed"
        @Volatile private var instance: ContactsProvider? = null

        fun get(context: Context): ContactsProvider =
            instance ?: synchronized(this) { instance ?: ContactsProvider(context).also { instance = it } }
    }
}
