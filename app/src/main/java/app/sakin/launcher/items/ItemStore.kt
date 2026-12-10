package app.sakin.launcher.items

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * On-device SQLite store for Items (its own file, so the expenses database is untouched).
 * Every function is a suspend function that runs on the IO dispatcher, so callers can use it from the
 * main thread. Reminders are kept in step automatically: add/update/done/delete all reschedule or cancel.
 */
class ItemStore private constructor(context: Context) : SQLiteOpenHelper(context.applicationContext, "items.db", null, 1) {

    private val app = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE item (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, text TEXT NOT NULL, " +
                "created_at INTEGER NOT NULL, due_at INTEGER, done_at INTEGER, recording_path TEXT, " +
                "source TEXT NOT NULL, notified INTEGER NOT NULL DEFAULT 0)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private val changed = MutableStateFlow(0L)

    /** Every Item, newest first, re-emitted after each change (also changes made by a notification action). */
    val items: Flow<List<Item>> = changed.map { queryAll() }.flowOn(Dispatchers.IO)

    private fun bump() { changed.update { it + 1 } }

    // ------------------------------------------------------------ writes

    /** Saves the Items (text exactly as given; blank text is skipped) and returns them with their ids. */
    suspend fun add(items: List<NewItem>): List<Item> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        val saved = ArrayList<Item>(items.size)
        db.beginTransaction()
        try {
            for (n in items) {
                if (n.text.isBlank()) continue
                val due = if (n.kind == ItemKind.TASK) n.dueAt else null
                val id = db.insert("item", null, ContentValues().apply {
                    put("kind", n.kind.name); put("text", n.text); put("created_at", now)
                    put("due_at", due); putNull("done_at"); put("recording_path", n.recordingPath)
                    put("source", n.source.name); put("notified", notifiedFor(due, now))
                })
                saved += Item(id, n.kind, n.text, now, due, null, n.recordingPath, n.source)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        saved.forEach { Reminders.sync(app, it) }
        if (saved.isNotEmpty()) bump()
        saved
    }

    suspend fun add(item: NewItem): Item? = add(listOf(item)).firstOrNull()

    /**
     * Saves an edit of text, kind and time only. Done is left exactly as stored now (a Task finished from a
     * notification while the editor was open stays finished); a Note never keeps a time or a Done mark.
     */
    suspend fun edit(id: Long, kind: ItemKind, text: String, dueAt: Long?) = withContext(Dispatchers.IO) {
        val old = getBlocking(id) ?: return@withContext
        val task = kind == ItemKind.TASK
        val due = if (task) dueAt else null
        val values = ContentValues().apply {
            put("kind", kind.name); put("text", text)
            put("due_at", due)
            if (!task) putNull("done_at")
            // A new time means a new reminder; an unchanged one must not ring twice.
            if (due != old.dueAt) put("notified", notifiedFor(due, System.currentTimeMillis()))
        }
        writableDatabase.update("item", values, "id = ?", arrayOf(id.toString()))
        Reminders.sync(app, getBlocking(id) ?: return@withContext)
        bump()
    }

    suspend fun setDone(id: Long, done: Boolean) = withContext(Dispatchers.IO) {
        val old = getBlocking(id) ?: return@withContext
        if (old.kind != ItemKind.TASK) return@withContext
        val v = ContentValues()
        if (done) v.put("done_at", System.currentTimeMillis()) else v.putNull("done_at")
        writableDatabase.update("item", v, "id = ?", arrayOf(id.toString()))
        Reminders.sync(app, old.copy(doneAt = if (done) 1L else null))
        bump()
    }

    /** Moves a Task's time (used by Snooze); rings again at the new time. */
    suspend fun snooze(id: Long, until: Long) = withContext(Dispatchers.IO) {
        val old = getBlocking(id) ?: return@withContext
        if (old.kind != ItemKind.TASK) return@withContext
        val v = ContentValues().apply { put("due_at", until); put("notified", 0) }
        writableDatabase.update("item", v, "id = ?", arrayOf(id.toString()))
        Reminders.sync(app, old.copy(dueAt = until))
        Reminders.cancelNotification(app, id)
        bump()
    }

    /**
     * Deletes the Item. Its Recording file is left alone so the Inbox can offer Undo; call [purgeRecording]
     * once the Undo window has passed (the daily cleanup also removes any leftover after 7 days).
     */
    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        writableDatabase.delete("item", "id = ?", arrayOf(id.toString()))
        Reminders.cancel(app, id)
        Reminders.cancelNotification(app, id)
        bump()
    }

    /** Puts a deleted Item back exactly as it was (same id), for Undo. */
    suspend fun restore(item: Item) = withContext(Dispatchers.IO) {
        writableDatabase.insertWithOnConflict("item", null, ContentValues().apply {
            put("id", item.id); put("kind", item.kind.name); put("text", item.text)
            put("created_at", item.createdAt); put("due_at", item.dueAt); put("done_at", item.doneAt)
            put("recording_path", item.recordingPath); put("source", item.source.name)
            put("notified", notifiedFor(item.dueAt, System.currentTimeMillis()))
        }, SQLiteDatabase.CONFLICT_REPLACE)
        Reminders.sync(app, item)
        bump()
    }

    suspend fun purgeRecording(item: Item) = withContext(Dispatchers.IO) {
        // One Voice capture can make several Items that share a Recording: keep the file while any of them remains.
        item.recordingPath?.let { if (query("recording_path = ?", arrayOf(it)).isEmpty()) deleteRecordingFile(it) }
    }

    fun markNotified(id: Long) {
        writableDatabase.update("item", ContentValues().apply { put("notified", 1) }, "id = ?", arrayOf(id.toString()))
    }

    // ------------------------------------------------------------ reads

    suspend fun all(): List<Item> = withContext(Dispatchers.IO) { queryAll() }

    suspend fun get(id: Long): Item? = withContext(Dispatchers.IO) { getBlocking(id) }

    /** Open Tasks whose time passed without a notification (phone was off, or the alarm was lost). */
    suspend fun missedReminders(now: Long): List<Item> = withContext(Dispatchers.IO) {
        query("kind = 'TASK' AND done_at IS NULL AND due_at IS NOT NULL AND due_at <= ? AND notified = 0", arrayOf(now.toString()))
    }

    // ------------------------------------------------------------ cleanup

    /**
     * Deletes Done Tasks older than 30 days, and Recordings older than 7 days (the files, and the link on the
     * Item, which stays). Also sweeps stray files in `filesDir/recordings` that no Item owns any more.
     */
    suspend fun cleanup(now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        var touched = db.delete("item", "kind = 'TASK' AND done_at IS NOT NULL AND done_at < ?", arrayOf((now - DONE_KEEP_MS).toString()))
        query("recording_path IS NOT NULL AND created_at < ?", arrayOf((now - RECORDING_KEEP_MS).toString())).forEach {
            deleteRecordingFile(it.recordingPath!!)
            db.update("item", ContentValues().apply { putNull("recording_path") }, "id = ?", arrayOf(it.id.toString()))
            touched++
        }
        File(app.filesDir, "recordings").listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() < now - RECORDING_KEEP_MS) f.delete()
        }
        if (touched > 0) bump()
    }

    // ------------------------------------------------------------ internals

    private fun notifiedFor(due: Long?, now: Long) = if (due != null && due <= now) 1 else 0

    private fun getBlocking(id: Long): Item? = query("id = ?", arrayOf(id.toString())).firstOrNull()

    private fun queryAll(): List<Item> = query(null, null)

    private fun query(where: String?, args: Array<String>?): List<Item> {
        val out = ArrayList<Item>()
        readableDatabase.query("item", COLUMNS, where, args, null, null, "created_at DESC, id DESC").use { c ->
            while (c.moveToNext()) out += c.toItem()
        }
        return out
    }

    private fun Cursor.toItem() = Item(
        id = getLong(0),
        kind = runCatching { ItemKind.valueOf(getString(1)) }.getOrDefault(ItemKind.NOTE),
        text = getString(2),
        createdAt = getLong(3),
        dueAt = if (isNull(4)) null else getLong(4),
        doneAt = if (isNull(5)) null else getLong(5),
        recordingPath = getString(6),
        source = runCatching { ItemSource.valueOf(getString(7)) }.getOrDefault(ItemSource.TYPED),
    )

    /** Only ever deletes inside the app's own files directory. */
    private fun deleteRecordingFile(path: String) {
        runCatching {
            val f = File(path).let { if (it.isAbsolute) it else File(app.filesDir, path) }
            if (f.canonicalPath.startsWith(app.filesDir.canonicalPath + File.separator)) f.delete()
        }
    }

    companion object {
        const val DONE_KEEP_MS = 30L * 24 * 3600 * 1000
        const val RECORDING_KEEP_MS = 7L * 24 * 3600 * 1000
        private val COLUMNS = arrayOf("id", "kind", "text", "created_at", "due_at", "done_at", "recording_path", "source")

        @Volatile private var instance: ItemStore? = null

        /** One store per process, so every screen and receiver sees the same change notifications. */
        fun get(context: Context): ItemStore =
            instance ?: synchronized(this) { instance ?: ItemStore(context.applicationContext).also { instance = it } }
    }
}
