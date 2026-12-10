package app.sakin.launcher.search

/** Turns a phone number as saved in Contacts into the digits `wa.me` wants. Pure; the country lookup is passed in. */
object WhatsAppNumber {
    /** Egyptian mobile in national form: 0 then ten digits starting with 1 (01012345678). */
    private val EGYPT_LOCAL = Regex("^0(1\\d{9})$")

    /**
     * International digits (country code first, no `+`, spaces, dashes or leading zeros), or null if none can be made.
     * [e164] formats a national number for a country ISO code ("EG"), or returns null; [simIso] is tried first,
     * then [networkIso], then Egypt.
     */
    fun digits(number: String, simIso: String?, networkIso: String?, e164: (String, String) -> String?): String? {
        val plain = Matching.toAsciiDigits(number).filter { it in '0'..'9' || it == '+' }
        if (plain.isEmpty()) return null
        val out = when {
            plain.startsWith("+") -> plain.drop(1)
            plain.startsWith("00") -> plain.drop(2)
            else -> EGYPT_LOCAL.matchEntire(plain)?.let { "20" + it.groupValues[1] } ?: run {
                val iso = listOf(simIso, networkIso).firstOrNull { !it.isNullOrBlank() }?.uppercase() ?: "EG"
                e164(plain, iso)?.filter { it in '0'..'9' } ?: plain
            }
        }.filter { it in '0'..'9' }
        // A leading 0 means we still have a national number; wa.me/0... never works.
        return out.takeIf { it.isNotEmpty() && !it.startsWith("0") }
    }
}
