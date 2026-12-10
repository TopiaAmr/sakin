package app.sakin.launcher.expenses

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import app.sakin.launcher.apps.normalizeForSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class ExpenseSnapshot(
    val transactions: List<Txn>,
    /** Financial SMS the rules couldn't read; the model can extract them. */
    val unparsed: List<Sms>,
    /** Merchants the model hasn't looked at yet. */
    val merchantsForAi: Int = 0,
)

class ExpenseRepository(private val context: Context) {

    val categorizer = Categorizer(context)
    val gemma = GemmaEngine(context)
    val store = ExpenseStore(context)
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val salaryRe = Regex("""(?i)\b(salary|payroll)\b|مرتب|راتب""")
    private val extracted = context.getSharedPreferences("ai_extracted_sms", Context.MODE_PRIVATE)

    fun hasSmsPermission() =
        context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** Cheap fingerprint of everything [load] depends on: newest SMS, SMS count, your edits, permission. */
    suspend fun signature(): String = withContext(Dispatchers.IO) {
        var top = 0L; var count = 0
        if (hasSmsPermission()) runCatching {
            context.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("_id"), null, null, "_id DESC")?.use { c ->
                count = c.count
                if (c.moveToFirst()) top = c.getLong(0)
            }
        }
        "$top:$count:${dataVersion(context)}:${hasSmsPermission()}:${gemma.isAvailable()}"
    }

    suspend fun load(days: Int = 3650): ExpenseSnapshot = withContext(Dispatchers.IO) {
        val started = android.os.SystemClock.elapsedRealtime()
        val txns = mutableListOf<Txn>()
        val unparsed = mutableListOf<Sms>()
        val ignored = mutableListOf<Sms>()
        val salaryNotices = mutableListOf<Sms>()
        if (hasSmsPermission()) {
            val since = System.currentTimeMillis() - days * 24L * 3600 * 1000
            SmsParser.usdRate = settings.getFloat("usd_rate", 54f).toDouble()
            for (sms in readInbox(since)) {
                if (!looksFinancial(sms)) continue
                if (salaryRe.containsMatchIn(sms.body)) salaryNotices += sms
                when (val r = SmsParser.parse(sms)) {
                    is SmsParser.ParseOutcome.Parsed -> txns += r.txn
                    is SmsParser.ParseOutcome.Unparsed -> fromAiCache(sms)?.let { txns += it } ?: run {
                        if (!extracted.contains(sms.id.toString())) unparsed += sms
                    }
                    SmsParser.ParseOutcome.Ignored -> ignored += sms
                }
            }
            dropDuplicateDebits(txns)
            markInternalTransfers(txns)
        }
        for (m in store.manualEntries()) {
            txns += Txn(
                smsId = -m.id, timestamp = m.timestamp, sender = "Manual", amount = m.amount,
                direction = m.direction, kind = Kind.OTHER, counterparty = m.note.ifBlank { null },
                body = "", category = m.category, manualId = m.id, note = m.note,
            ).also { it.userSet = true }
        }
        val choices = store.choices()
        for (t in txns) {
            t.status = t.defaultStatus()
            if (t.manualId == 0L) {
                t.category = categorizer.categorize(t)
                if (t.direction == Direction.IN && !t.internal &&
                    (t.kind == Kind.SALARY_NOTICE || isSalary(t, salaryNotices))) t.category = Categories.SALARY
            }
            choices[t.key]?.let { c ->
                c.status?.let { t.status = it; t.userSet = true }
                c.category?.let { t.category = it; t.userSet = true }
                c.amount?.let { t.amount = it }
            }
        }
        debugDump(txns, unparsed, ignored)
        val forAi = txns.filter { it.category == null && it.counterparty != null && it.status != Status.EXCLUDED &&
            !categorizer.aiTried(it.counterparty) }
            .distinctBy { categorizer.key(it.counterparty!!) }.size
        android.util.Log.i("SakinPerf", "load: ${android.os.SystemClock.elapsedRealtime() - started} ms, ${txns.size} txns")
        ExpenseSnapshot(txns.sortedByDescending { it.timestamp }, unparsed, forAi)
    }

    /** Today's USD→EGP rate from open.er-api.com, fetched at most once a day; falls back to the last one. */
    suspend fun refreshUsdRate(): Double = withContext(Dispatchers.IO) {
        val today = java.time.LocalDate.now().toString()
        if (settings.getString("usd_rate_day", null) != today) runCatching {
            val conn = java.net.URL("https://open.er-api.com/v6/latest/USD").openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 4000; conn.readTimeout = 4000
            val json = conn.inputStream.bufferedReader().use { it.readText() }
            val rate = org.json.JSONObject(json).getJSONObject("rates").getDouble("EGP")
            if (rate in 10.0..500.0) settings.edit().putFloat("usd_rate", rate.toFloat()).putString("usd_rate_day", today).apply()
        }
        settings.getFloat("usd_rate", 54f).toDouble()
    }

    /** Saves your decision for one transaction; optionally teaches the merchant's category. */
    suspend fun saveChoice(txn: Txn, status: Status, category: String?, applyToMerchant: Boolean, amount: Double? = null) =
        withContext(Dispatchers.IO) {
            if (txn.manualId > 0) {
                store.upsertManual(
                    ManualEntry(txn.manualId, txn.timestamp, txn.amount,
                        if (status == Status.INCOME) Direction.IN else Direction.OUT, category, txn.note)
                )
                if (status == Status.EXCLUDED) store.deleteManual(txn.manualId)
                return@withContext
            }
            store.setChoice(txn.key, Choice(status, category, amount?.takeIf { txn.amount == 0.0 || txn.kind == Kind.SALARY_NOTICE }))
            if (applyToMerchant && category != null) txn.counterparty?.let { categorizer.rememberUser(it, category) }
        }

    suspend fun addManual(entry: ManualEntry) = withContext(Dispatchers.IO) { store.upsertManual(entry) }

    /**
     * Runs the on-device model: reads SMS the rules couldn't, then suggests categories for
     * merchants it hasn't seen. Low-confidence answers leave the merchant uncategorized.
     */
    suspend fun runAi(snapshot: ExpenseSnapshot, onProgress: (done: Int, total: Int) -> Unit) {
        val total0 = snapshot.unparsed.size + snapshot.merchantsForAi
        var done = 0
        for (sms in snapshot.unparsed) {
            val e = gemma.extract(sms.body)
            extracted.edit().putString(
                sms.id.toString(),
                e?.let { "${it.direction}|${it.amount}|${it.counterparty}" } ?: "NONE"
            ).apply()
            onProgress(++done, total0)
        }
        // Re-load so merchants from newly read SMS are included too.
        val fresh = load()
        val merchants = fresh.transactions
            .filter { it.category == null && it.counterparty != null && it.status != Status.EXCLUDED &&
                !categorizer.aiTried(it.counterparty) }
            .distinctBy { categorizer.key(it.counterparty!!) }
        val total = done + merchants.size
        for (t in merchants) {
            val name = categorizer.forModel(t.counterparty!!)
            val guess = if (name == null) null else gemma.categorize(name, t.body).category
            categorizer.rememberAi(t.counterparty, guess)
            onProgress(++done, total)
        }
    }

    /** Writes a TSV of how each SMS was read, only when a `debug_dump` file exists (developer aid). */
    private fun debugDump(txns: List<Txn>, unparsed: List<Sms>, ignored: List<Sms>) {
        val dir = context.getExternalFilesDir(null) ?: return
        if (!java.io.File(dir, "debug_dump").exists()) return
        java.io.File(dir, "parsed.tsv").printWriter().use { w ->
            txns.forEach { t ->
                w.println(listOf(t.timestamp, t.sender, t.direction, t.kind, t.amount, t.counterparty, t.category, t.internal,
                    t.body.replace(Regex("\\s+"), " ")).joinToString("\t"))
            }
            ignored.forEach { w.println(listOf(it.date, it.sender, "IGNORED", "", "", "", "", "", it.body.replace(Regex("\\s+"), " ")).joinToString("\t")) }
            unparsed.forEach { w.println(listOf(it.date, it.sender, "UNPARSED", "", "", "", "", "", it.body.replace(Regex("\\s+"), " ")).joinToString("\t")) }
        }
    }

    private fun fromAiCache(sms: Sms): Txn? {
        val v = extracted.getString(sms.id.toString(), null) ?: return null
        val p = v.split('|')
        if (p.size < 3) return null
        val dir = runCatching { Direction.valueOf(p[0]) }.getOrNull() ?: return null
        val kind = if (dir == Direction.IN) Kind.TRANSFER_IN else Kind.PURCHASE
        return Txn(sms.id, sms.date, sms.sender, p[1].toDoubleOrNull() ?: return null, dir, kind, p[2], sms.body)
    }

    private fun readInbox(since: Long): List<Sms> {
        val out = mutableListOf<Sms>()
        context.contentResolver.query(
            Uri.parse("content://sms/inbox"),
            arrayOf("_id", "address", "body", "date"),
            "date >= ?", arrayOf(since.toString()), "date DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                out += Sms(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3))
            }
        }
        return out
    }

    private val financialSenders = setOf(
        "egbank", "hsbc", "bank nxt", "banknxt", "myfawry", "fawry", "vf-cash", "valu", "premiumcard",
        "banque misr", "bm", "cib", "nbe", "qnb", "aaib", "adib", "alexbank", "sympl", "contact now",
        "mnyfellows", "instapay", "etisalat cash", "orange cash", "we pay", "telda", "khazna", "paymob",
    )
    private val financialHint = Regex("""(?i)\b(card|account|balance|debited|credited|EGP|IPN)\b|بطاقة|حساب|رصيد|جنيه""")

    fun looksFinancial(sms: Sms): Boolean {
        val s = sms.sender.lowercase()
        if (financialSenders.any { s == it || s.startsWith(it) }) return true
        // Unknown short-code senders still count if the text clearly talks about money.
        return !s.startsWith("+") && financialHint.containsMatchIn(sms.body) &&
            Regex("""\d""").containsMatchIn(sms.body)
    }

    /**
     * Flags money moved between the owner's own accounts so it isn't counted as spending:
     *  1. an outgoing transfer and an incoming one of the same amount within 10 minutes, and
     *  2. incoming transfers from the owner's own name (auto-detected as the most frequent
     *     sender of incoming InstaPay transfers that are also matched by rule 1).
     */
    /** "JOHN AHMED SAMIR HASSAN" / "John Ahmed EL Samir Has**" / "john ahmed" → "john ahmed". */
    private fun ownerKey(name: String): String {
        val w = normalizeForSearch(name).replace(Regex("[^\\p{L} ]"), " ").split(' ').filter { it.isNotBlank() }
        return w.take(2).joinToString(" ")
    }

    /** The SMS itself says salary, or a bank's "your salary has been credited" notice arrived near it. */
    private fun isSalary(t: Txn, notices: List<Sms>) =
        salaryRe.containsMatchIn(t.body) || notices.any {
            it.sender.equals(t.sender, ignoreCase = true) && abs(it.date - t.timestamp) < 3 * 3600 * 1000L
        }

    /** EGBANK sends a bare "amount debited from your account" next to the real purchase/transfer SMS. */
    private fun dropDuplicateDebits(txns: MutableList<Txn>) {
        val window = 15 * 60 * 1000L
        txns.removeAll { d ->
            d.kind == Kind.ACCOUNT_DEBIT && txns.any {
                it !== d && it.kind != Kind.ACCOUNT_DEBIT && it.sender.equals(d.sender, true) &&
                    abs(it.amount - d.amount) < 0.01 && abs(it.timestamp - d.timestamp) < window
            }
        }
    }

    private fun markInternalTransfers(txns: List<Txn>) {
        // Dollars leaving the USD account with no card purchase behind them (those were dropped as duplicates):
        // exchanged to EGP or moved to savings — your own money either way.
        txns.filter { it.kind == Kind.ACCOUNT_DEBIT && it.foreign != null }.forEach { it.internal = true }
        // A cancelled purchase or reversed transfer cancels out the original.
        for (r in txns.filter { it.kind == Kind.REVERSAL }) {
            txns.filter {
                it.direction == Direction.OUT && !it.internal && it.sender.equals(r.sender, true) &&
                    abs(it.amount - r.amount) < 0.01 && it.timestamp <= r.timestamp &&
                    r.timestamp - it.timestamp < 7 * 24 * 3600 * 1000L
            }.maxByOrNull { it.timestamp }?.let { it.internal = true; r.internal = true }
        }
        // Paying your own credit card / topping up your own Fawry card: the matching outgoing transfer is yours too.
        for (c in txns.filter { it.kind == Kind.CARD_PAYMENT || it.counterparty.equals("InstaPay top-up", true) }) {
            c.internal = true
            txns.firstOrNull {
                it.direction == Direction.OUT && !it.internal && abs(it.amount - c.amount) < 0.01 &&
                    abs(it.timestamp - c.timestamp) < 30 * 60 * 1000L
            }?.internal = true
        }
        val window = 30 * 60 * 1000L
        val outs = txns.filter { it.direction == Direction.OUT && it.kind == Kind.TRANSFER_OUT }
        val ins = txns.filter { it.direction == Direction.IN && it.kind == Kind.TRANSFER_IN }
        val ownerNameVotes = HashMap<String, Int>()
        for (i in ins) {
            val match = outs.firstOrNull {
                !it.internal && it.sender != i.sender && abs(it.amount - i.amount) < 0.01 &&
                    abs(it.timestamp - i.timestamp) < window
            } ?: continue
            match.internal = true; i.internal = true
            i.counterparty?.let { ownerNameVotes.merge(ownerKey(it), 1, Int::plus) }
        }
        // The owner's name, as the first two words + a hint of the third (banks spell "Elsaid/Elsayed/EL Sayed"
        // differently and truncate it). Transfers to or from that name are between your own accounts.
        val owner = ownerNameVotes.filter { it.value >= 2 && it.key.isNotBlank() }.maxByOrNull { it.value }?.key
        if (owner != null) {
            for (t in txns) {
                if (t.internal || (t.kind != Kind.TRANSFER_IN && t.kind != Kind.TRANSFER_OUT)) continue
                if (ownerKey(t.counterparty ?: continue) == owner) t.internal = true
            }
            // …and the other leg of each such move, if we saw it.
            for (t in txns.filter { it.internal && (it.kind == Kind.TRANSFER_IN || it.kind == Kind.TRANSFER_OUT) }) {
                txns.firstOrNull {
                    !it.internal && it.direction != t.direction && abs(it.amount - t.amount) < 0.01 &&
                        abs(it.timestamp - t.timestamp) < window
                }?.internal = true
            }
        }
        // Paying your own credit card by InstaPay ("to HSBC CREDIT").
        txns.filter { it.kind == Kind.TRANSFER_OUT && it.counterparty?.contains(Regex("(?i)\\bcredit( card)?\\b")) == true }
            .forEach { it.internal = true }
        // Card repayments: the purchases were already counted when they happened, so the
        // repayment — and a card payment "at Fawry" for (almost) the same amount — isn't new spending.
        for (r in txns.filter { it.kind == Kind.REPAYMENT }) {
            r.internal = true
            txns.firstOrNull {
                it.kind == Kind.PURCHASE && !it.internal && it.counterparty?.contains("fawry", true) == true &&
                    abs(it.timestamp - r.timestamp) < 15 * 60 * 1000 && abs(it.amount - r.amount) <= r.amount * 0.03
            }?.internal = true
        }
    }
}
