package app.sakin.launcher.expenses

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** What the user decided for one transaction. Null fields = "use the automatic value". */
data class Choice(val status: Status?, val category: String?, val amount: Double? = null)

data class ManualEntry(
    val id: Long,
    val timestamp: Long,
    val amount: Double,
    val direction: Direction,
    val category: String?,
    val note: String,
)

/** Small on-device SQLite store: per-transaction choices and manually added entries. */
/** Bumped on every change to your choices/entries/merchant rules, so the UI knows when to re-read. */
fun bumpDataVersion(context: Context) {
    val p = context.getSharedPreferences("data_meta", Context.MODE_PRIVATE)
    p.edit().putLong("version", p.getLong("version", 0) + 1).apply()
}

fun dataVersion(context: Context) = context.getSharedPreferences("data_meta", Context.MODE_PRIVATE).getLong("version", 0)

class ExpenseStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "sakin.db", null, 2) {

    private val app = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE choice (txn_key TEXT PRIMARY KEY, status TEXT, category TEXT, updated INTEGER, amount REAL)")
        db.execSQL(
            "CREATE TABLE manual (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, amount REAL NOT NULL, " +
                "direction TEXT NOT NULL, category TEXT, note TEXT NOT NULL DEFAULT '')"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE choice ADD COLUMN amount REAL")
    }

    fun choices(): Map<String, Choice> {
        val out = HashMap<String, Choice>()
        readableDatabase.rawQuery("SELECT txn_key, status, category, amount FROM choice", null).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = Choice(
                    c.getString(1)?.let { runCatching { Status.valueOf(it) }.getOrNull() },
                    c.getString(2),
                    if (c.isNull(3)) null else c.getDouble(3),
                )
            }
        }
        return out
    }

    fun setChoice(key: String, choice: Choice) {
        writableDatabase.insertWithOnConflict("choice", null, ContentValues().apply {
            put("txn_key", key)
            put("status", choice.status?.name)
            put("category", choice.category)
            put("amount", choice.amount)
            put("updated", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        bumpDataVersion(app)
    }

    fun manualEntries(): List<ManualEntry> {
        val out = mutableListOf<ManualEntry>()
        readableDatabase.rawQuery("SELECT id, ts, amount, direction, category, note FROM manual", null).use { c ->
            while (c.moveToNext()) {
                out += ManualEntry(c.getLong(0), c.getLong(1), c.getDouble(2), Direction.valueOf(c.getString(3)),
                    c.getString(4), c.getString(5).orEmpty())
            }
        }
        return out
    }

    fun upsertManual(e: ManualEntry): Long {
        val values = ContentValues().apply {
            put("ts", e.timestamp); put("amount", e.amount); put("direction", e.direction.name)
            put("category", e.category); put("note", e.note)
        }
        val id = if (e.id > 0) {
            writableDatabase.update("manual", values, "id = ?", arrayOf(e.id.toString())); e.id
        } else writableDatabase.insert("manual", null, values)
        bumpDataVersion(app)
        return id
    }

    fun deleteManual(id: Long) {
        writableDatabase.delete("manual", "id = ?", arrayOf(id.toString()))
        bumpDataVersion(app)
    }
}
