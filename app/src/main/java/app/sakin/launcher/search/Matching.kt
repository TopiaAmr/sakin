package app.sakin.launcher.search

import app.sakin.launcher.apps.normalizeForSearch

/**
 * How a normalized query matches a normalized key. Pure (no android.*), shared by the app drawer and the Search panel
 * so both rank prefix > word start > contains > initials the same way.
 */
object Matching {
    const val PREFIX = 4
    const val WORD_START = 3
    const val CONTAINS = 2
    const val INITIALS = 1
    const val NONE = 0

    /** Both [key] and [q] must already be [norm]alized. */
    fun tier(key: String, q: String): Int {
        if (q.isEmpty()) return NONE
        return when {
            key.startsWith(q) -> PREFIX
            key.split(' ').any { it.startsWith(q) } -> WORD_START
            key.contains(q) -> CONTAINS
            key.split(' ').mapNotNull { it.firstOrNull() }.joinToString("").startsWith(q) -> INITIALS
            else -> NONE
        }
    }

    /** Tier to a score; always a multiple of 100, so providers can add 0..90 of bonus without crossing tiers. */
    fun score(tier: Int): Int = when (tier) {
        PREFIX -> 900
        WORD_START -> 700
        CONTAINS -> 500
        INITIALS -> 300
        else -> 0
    }

    /** Lower-case, accent-free, Arabic letters folded, Arabic-Indic digits turned into 0-9. */
    fun norm(s: String): String = normalizeForSearch(toAsciiDigits(s)).trim()

    /** ٠-٩ (Arabic-Indic) and ۰-۹ (Persian) to 0-9. */
    fun toAsciiDigits(s: String): String {
        if (s.none { it in '٠'..'٩' || it in '۰'..'۹' }) return s
        return buildString(s.length) {
            for (c in s) append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    else -> c
                }
            )
        }
    }

    fun digitsOf(s: String): String = toAsciiDigits(s).filter { it in '0'..'9' }
}
