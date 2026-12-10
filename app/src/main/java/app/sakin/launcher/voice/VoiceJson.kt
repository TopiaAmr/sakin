package app.sakin.launcher.voice

import app.sakin.launcher.items.ItemKind
import app.sakin.launcher.items.ItemSource
import app.sakin.launcher.items.NewItem
import app.sakin.launcher.items.TimeParser
import java.time.ZoneId

// Pure Kotlin (no android.* imports) so the parsing and its tests run on the plain JVM.

/** One Item as Gemma heard it, plus the spoken time words so the preview can show what was understood. */
data class VoiceItem(val item: NewItem, val timePhrase: String?)

/** Turns Gemma's reply to the Voice capture prompt into Items. */
object VoiceJson {

    data class Parsed(val kind: ItemKind, val text: String, val timePhrase: String?)

    const val MAX_ITEMS = 12

    /** Drops a ```json ... ``` fence if the model added one. */
    fun stripFences(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.substringAfter('\n', "").trim()
            if (s.endsWith("```")) s = s.removeSuffix("```").trim()
        }
        return s
    }

    /** Null when the reply is not usable JSON (caller falls back to a plain transcript). An empty list means "nothing said". */
    fun parse(raw: String): List<Parsed>? {
        val s = stripFences(raw)
        val start = s.indexOfFirst { it == '[' || it == '{' }
        if (start < 0) return null
        val value = try { Reader(s, start).readValue() } catch (_: Exception) { return null }
        val objects: List<*> = when (value) {
            is List<*> -> value
            is Map<*, *> -> listOf(value)
            else -> return null
        }
        val seen = HashSet<String>()
        val out = ArrayList<Parsed>()
        for (o in objects) {
            val m = o as? Map<*, *> ?: continue
            val text = ((m["text"] ?: m["content"]) as? String)?.trim().orEmpty()
            if (text.isEmpty() || !seen.add(text.lowercase())) continue // the model sometimes repeats an item
            val phrase = (m["time_phrase"] as? String)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
            val kind = when ((m["kind"] as? String)?.trim()?.uppercase()) {
                "TASK" -> ItemKind.TASK
                "NOTE" -> ItemKind.NOTE
                else -> if (phrase != null) ItemKind.TASK else ItemKind.NOTE
            }
            out += Parsed(kind, text, phrase)
            if (out.size >= MAX_ITEMS) break
        }
        // Items were there but none usable (wrong keys, empty texts): treat it as not-JSON so the fallback runs.
        if (out.isEmpty() && objects.isNotEmpty()) return null
        return out
    }

    /**
     * Builds the Items. The time comes from [TimeParser] (never from the model): first the spoken time phrase,
     * then the text itself for Tasks. An Item whose time resolves is a Task.
     */
    fun toItems(parsed: List<Parsed>, now: Long, recordingPath: String?, zone: ZoneId = ZoneId.systemDefault()): List<VoiceItem> =
        parsed.map { p ->
            var due = p.timePhrase?.let { TimeParser.parse(it, now, zone).dueAt }
            if (due == null && p.kind == ItemKind.TASK) due = TimeParser.parse(p.text, now, zone).dueAt
            val kind = if (due != null) ItemKind.TASK else p.kind
            VoiceItem(NewItem(kind, p.text, due.takeIf { kind == ItemKind.TASK }, recordingPath, ItemSource.VOICE), p.timePhrase)
        }

    /** Minimal JSON reader: objects, arrays, strings, numbers, booleans, null. Throws on malformed or truncated input. */
    private class Reader(val s: String, var i: Int) {
        fun readValue(): Any? {
            ws()
            return when (val c = s[i]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                else -> {
                    val st = i
                    while (i < s.length && s[i] !in ",}] \n\r\t") i++
                    when (val tok = s.substring(st, i)) {
                        "null" -> null
                        "true" -> true
                        "false" -> false
                        else -> tok.toDoubleOrNull() ?: throw IllegalArgumentException("bad token '$c' at $st")
                    }
                }
            }
        }

        private fun readObject(): Map<String, Any?> {
            i++ // {
            val m = LinkedHashMap<String, Any?>()
            ws()
            if (s[i] == '}') { i++; return m }
            while (true) {
                ws()
                val k = readString()
                ws(); expect(':')
                m[k] = readValue()
                ws()
                when (s[i++]) { ',' -> continue; '}' -> return m; else -> throw IllegalArgumentException("object") }
            }
        }

        private fun readArray(): List<Any?> {
            i++ // [
            val l = ArrayList<Any?>()
            ws()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l += readValue()
                ws()
                when (s[i++]) { ',' -> continue; ']' -> return l; else -> throw IllegalArgumentException("array") }
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                when (val c = s[i++]) {
                    '"' -> return sb.toString()
                    '\\' -> when (val e = s[i++]) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun expect(c: Char) { if (s[i] != c) throw IllegalArgumentException("expected $c at $i"); i++ }
        private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
    }
}
