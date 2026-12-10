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
import app.sakin.launcher.settings.SettingsKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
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

    fun modelFile(): File? =
        context.getExternalFilesDir(null)?.listFiles { f -> f.name.endsWith(".litertlm") }
            ?.maxByOrNull { it.length() }

    fun isAvailable() = modelFile() != null

    /** Same as [isAvailable] but lists the directory off the main thread. */
    suspend fun hasModel(): Boolean = withContext(Dispatchers.IO) { isAvailable() }

    /**
     * Starts the process-wide engine, or reuses it. [audio] adds the audio encoder (always on CPU: the GPU backend
     * rejects it at init), needed by Voice capture only; an engine without it is replaced, so there is never
     * more than one engine in memory. The main backend is GPU when the device supports it, else CPU.
     */
    private suspend fun ensureEngine(audio: Boolean): Engine = withContext(Dispatchers.Default) {
        engine?.let { if (!audio || engineHasAudio) return@withContext it }
        closeEngine()
        val file = modelFile() ?: error("No .litertlm model found")
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        // A GPU failure with the audio encoder must not push text-only Expenses onto the CPU, so the flags are separate.
        val failKey = if (audio) "gpu_audio_failed" else "gpu_failed"
        // Settings > Voice & AI > "Use GPU" off writes force_cpu; a GPU failure sets failKey (turning "Use GPU" on clears it).
        val order = if (prefs.getBoolean(SettingsKeys.FORCE_CPU, false) || prefs.getBoolean(failKey, false)) listOf("cpu") else listOf("gpu", "cpu")
        var last: Throwable? = null
        for (name in order) {
            val e = Engine(
                EngineConfig(
                    modelPath = file.absolutePath,
                    backend = if (name == "gpu") Backend.GPU() else Backend.CPU(),
                    audioBackend = if (audio) Backend.CPU() else null,
                    cacheDir = context.cacheDir.path,
                )
            )
            val ok = runCatching { e.initialize() }.onFailure { last = it; Log.w(TAG, "$name backend failed", it) }.isSuccess
            if (ok) {
                Log.i(TAG, "Gemma running on $name (audio=$audio)")
                backendName = name
                engine = e
                engineHasAudio = audio
                return@withContext e
            }
            runCatching { e.close() }
            if (name == "gpu") prefs.edit().putBoolean(failKey, true).apply()
        }
        throw last ?: IllegalStateException("No backend")
    }

    /** "gpu" or "cpu" once the engine has started. */
    var backendName: String?
        get() = sharedBackend
        private set(v) { sharedBackend = v }

    private suspend fun ask(system: String, prompt: String): String = mutex.withLock {
        run {
            val e = ensureEngine(audio = false)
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
    }

    /** One audio question to the model. [wav] is 16 kHz mono 16-bit PCM WAV bytes including the header. */
    class AudioSession internal constructor(private val engine: Engine) {
        suspend fun ask(prompt: String, wav: ByteArray): String = withContext(Dispatchers.Default) {
            engine.createConversation(
                ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))
            ).use { conv ->
                // Text part first, then the audio.
                val reply = conv.sendMessage(Contents.of(Content.Text(prompt), Content.AudioBytes(wav)))
                reply.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }.trim()
            }
        }
    }

    /**
     * Runs [block] with an audio-capable engine, holding the engine lock, and releases the engine afterwards
     * (Voice capture is occasional; the model holds ~1–2 GB). [onReady] is called once the engine has loaded.
     */
    suspend fun <T> audioSession(onReady: () -> Unit = {}, block: suspend (AudioSession) -> T): T = mutex.withLock {
        try {
            val e = ensureEngine(audio = true)
            onReady()
            block(AudioSession(e))
        } finally {
            // Native close can take a while: never on Main, and never skipped by cancellation.
            withContext(NonCancellable + Dispatchers.Default) { closeEngine() }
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

    /** Releases the model once any running request has finished. Safe to call from the main thread. */
    fun close() {
        CoroutineScope(Dispatchers.Default).launch { mutex.withLock { closeEngine() } }
    }

    private fun closeEngine() {
        engine?.let { runCatching { it.close() } }
        engine = null; engineHasAudio = false
    }

    companion object {
        private const val TAG = "SakinGemma"

        // One engine per process, shared by every GemmaEngine instance (Expenses and Voice capture).
        private val mutex = Mutex()
        private var engine: Engine? = null
        private var engineHasAudio = false
        @Volatile private var sharedBackend: String? = null
    }
}
