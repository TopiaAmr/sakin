package app.sakin.launcher.voice

import android.util.Log
import app.sakin.launcher.expenses.GemmaEngine
import app.sakin.launcher.items.ItemKind
import app.sakin.launcher.items.ItemSource
import app.sakin.launcher.items.NewItem
import java.io.File

/** Thrown when there is no `.litertlm` model on the phone, so Voice capture cannot run. */
class NoModelException : Exception("No model file")

/** Voice capture: a Recording goes to Gemma (on the phone) and comes back as Items. */
object VoiceToItems {
    private const val TAG = "SakinVoice"

    const val PROMPT_TRANSCRIBE = "Transcribe this audio exactly as spoken. Keep the original language(s); do not translate. Output only the transcript."

    /** One compact JSON line, never repeats items, keeps the spoken language, with a one-line example. */
    const val PROMPT_JSON = "Listen to this voice memo (Egyptian Arabic and/or English, possibly mixed). " +
        "Reply with ONLY a compact one-line JSON array, no markdown, no explanation. Each element is one distinct item: " +
        "{\"kind\":\"TASK\" or \"NOTE\",\"text\":\"...\",\"time_phrase\":\"...\" or null}. " +
        "TASK = something the speaker must do or be reminded of. NOTE = an idea, fact or thought. " +
        "Never repeat an item. Keep text in the language it was spoken in; never translate. " +
        "time_phrase = the spoken time words copied as spoken, or null. " +
        "Example: [{\"kind\":\"TASK\",\"text\":\"Call Ahmed\",\"time_phrase\":\"tomorrow at 5\"},{\"kind\":\"NOTE\",\"text\":\"فكرة: نعمل تطبيق\",\"time_phrase\":null}]"

    /**
     * Converts [wav] (16 kHz mono 16-bit WAV) into Items, every one carrying [recordingPath]. Heavy: call it off
     * the main thread. [onModelReady] fires when the model has loaded and the listening starts.
     * Returns an empty list when nothing was said. Falls back to one Note with the raw words if the JSON is unusable.
     */
    suspend fun convert(
        gemma: GemmaEngine,
        wav: File,
        recordingPath: String?,
        onModelReady: () -> Unit = {},
        now: Long = System.currentTimeMillis(),
    ): List<VoiceItem> {
        if (!gemma.isAvailable()) throw NoModelException()
        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { wav.readBytes() }
        return gemma.audioSession(onReady = onModelReady) { s ->
            val raw = s.ask(PROMPT_JSON, bytes)
            Log.i(TAG, "raw: $raw")
            val parsed = VoiceJson.parse(raw)
            if (parsed != null) return@audioSession VoiceJson.toItems(parsed, now, recordingPath)
            // Not JSON: ask for a plain transcript and keep it as one Note (or use what the model said).
            val transcript = try { s.ask(PROMPT_TRANSCRIBE, bytes) }
                catch (c: kotlinx.coroutines.CancellationException) { throw c }
                catch (_: Throwable) { "" }
            val text = transcript.ifBlank { VoiceJson.stripFences(raw) }
            if (text.isBlank()) emptyList()
            else listOf(VoiceItem(NewItem(ItemKind.NOTE, text.trim(), null, recordingPath, ItemSource.VOICE), null))
        }
    }
}
