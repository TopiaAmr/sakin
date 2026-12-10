package app.sakin.launcher.expenses

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Thin wrapper over LiteRT-LM running Gemma fully on-device. Nothing leaves the phone.
 *
 * The model file (any `*.litertlm`, e.g. gemma-4-E2B-it) lives in the app's external
 * files dir: /sdcard/Android/data/app.sakin.launcher/files/
 */
class GemmaEngine(private val context: Context) {

    private val mutex = Mutex()
    private var engine: Engine? = null

    fun modelFile(): File? =
        context.getExternalFilesDir(null)?.listFiles { f -> f.name.endsWith(".litertlm") }
            ?.maxByOrNull { it.length() }

    fun isAvailable() = modelFile() != null

    private suspend fun ensureEngine(): Engine = withContext(Dispatchers.Default) {
        engine?.let { return@withContext it }
        val file = modelFile() ?: error("No .litertlm model found")
        // GPU (OpenCL) is several times faster when the device supports it; fall back to CPU otherwise.
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val order = if (prefs.getBoolean("gpu_failed", false)) listOf("cpu") else listOf("gpu", "cpu")
        var last: Throwable? = null
        for (name in order) {
            val e = Engine(
                EngineConfig(
                    modelPath = file.absolutePath,
                    backend = if (name == "gpu") Backend.GPU() else Backend.CPU(),
                    cacheDir = context.cacheDir.path,
                )
            )
            val ok = runCatching { e.initialize() }.onFailure { last = it; Log.w(TAG, "$name backend failed", it) }.isSuccess
            if (ok) {
                Log.i(TAG, "Gemma running on $name")
                backendName = name
                engine = e
                return@withContext e
            }
            runCatching { e.close() }
            if (name == "gpu") prefs.edit().putBoolean("gpu_failed", true).apply()
        }
        throw last ?: IllegalStateException("No backend")
    }

    /** "gpu" or "cpu" once the engine has started. */
    @Volatile var backendName: String? = null
        private set

    private suspend fun ask(system: String, prompt: String): String = mutex.withLock {
        val e = ensureEngine()
        withContext(Dispatchers.Default) {
            e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(system),
                    samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                )
            ).use { conv ->
                val reply = conv.sendMessage(prompt)
                reply.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }.trim()
            }
        }
    }

    data class Guess(val category: String?, val confidence: Int)

    /**
     * Asks the model for a category plus a 0–100 confidence. Returns category = null when the
     * model is unsure (or below [minConfidence]) so the transaction stays uncategorized.
     */
    suspend fun categorize(merchant: String, exampleSms: String, minConfidence: Int = 80): Guess {
        // Ask twice with the categories in a different order; small models answer confidently
        // even when guessing, so we only keep an answer they give consistently.
        val a = askCategory(merchant, exampleSms, Categories.forModel)
        if (a.category == null || a.confidence < minConfidence) return Guess(null, a.confidence)
        val b = askCategory(merchant, exampleSms, Categories.forModel.reversed())
        return if (b.category == a.category && b.confidence >= minConfidence) a else Guess(null, minOf(a.confidence, b.confidence))
    }

    private suspend fun askCategory(merchant: String, exampleSms: String, cats: List<String>): Guess {
        val list = cats.joinToString(", ")
        val reply = runCatching {
            ask(
                system = "You categorize card payments made in Egypt by merchant name. Allowed categories: $list. " +
                    "Reply on one line as <category>|<confidence 0-100>. Give high confidence only if you recognise " +
                    "the business and know what it sells. If the name is a person, a bank, a payment service, a code " +
                    "or anything you don't recognise, reply Uncategorized|0.",
                prompt = "Merchant: $merchant" + if (exampleSms.isNotBlank()) "\nBank SMS: ${exampleSms.take(200)}" else "",
            )
        }.onFailure { Log.w(TAG, "categorize failed", it) }.getOrDefault("Uncategorized|0")
        val line = reply.lineSequence().firstOrNull { '|' in it } ?: reply
        val cat = cats.firstOrNull { line.substringBefore('|').contains(it, ignoreCase = true) }
        val conf = line.substringAfter('|', "0").filter { it.isDigit() }.take(3).toIntOrNull() ?: 0
        return Guess(cat, if (cat == null) 0 else conf)
    }

    data class Extracted(val direction: Direction, val amount: Double, val counterparty: String)

    /** Reads a bank/wallet SMS the rules couldn't parse (often Arabic). Null = not a completed transaction. */
    suspend fun extract(sms: String): Extracted? {
        val reply = runCatching {
            ask(
                system = "You read Egyptian bank and mobile-wallet SMS (Arabic or English). " +
                    "If the SMS confirms money that already left or entered the account, reply exactly in the form " +
                    "OUT|<amount>|<merchant or person> or IN|<amount>|<sender>. Amount is a plain number in EGP. " +
                    "For ads, reminders, OTPs, failed or pending transactions reply NONE.",
                prompt = sms.take(500),
            )
        }.onFailure { Log.w(TAG, "extract failed", it) }.getOrDefault("NONE")
        val parts = reply.lineSequence().first().split('|').map { it.trim() }
        if (parts.size < 3) return null
        val dir = when (parts[0].uppercase()) { "OUT" -> Direction.OUT; "IN" -> Direction.IN; else -> return null }
        val amount = SmsParser.normalizeDigits(parts[1]).replace(",", "").filter { it.isDigit() || it == '.' }
            .toDoubleOrNull() ?: return null
        if (amount <= 0) return null
        return Extracted(dir, amount, parts[2].ifBlank { "Unknown" })
    }

    fun close() {
        engine?.close(); engine = null
    }

    companion object { private const val TAG = "SakinGemma" }
}
