package app.sakin.launcher.search

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.pow

/**
 * A safe calculator: a hand-written recursive-descent parser, no script engine, no reflection.
 *
 * ```
 * expr   = term { ('+' | '-') term }          a + b%  means  a + a*b/100
 * term   = unary { ('*' | '×' | 'x' | '/' | '÷' | '%' | implicit) unary }
 * unary  = ('-' | '+') unary | power
 * power  = postfix [ '^' unary ]              right-associative; -2^2 = -4
 * postfix= atom { '%' }                       a trailing % divides by 100
 * atom   = number | '(' expr ')'
 * ```
 * `%` is "modulo" when an operand follows it (`10 % 3`) and "percent" otherwise (`50%`, `200 * 10%`).
 * Input may use Arabic-Indic digits and the Arabic decimal/thousands/comma marks.
 */
object Calculator {

    /** The value of [input], or null if it is not a complete expression with an operator, or is not finite (1/0). */
    fun evaluate(input: String): Double? {
        if (input.length > MAX_LENGTH) return null
        val s = normalize(input).trim()
        if (s.isEmpty()) return null
        // Phone numbers and dates are not sums: "0100 123 4567", "0100-123-4567", "2024-12-10", "12-10".
        // ("10 - 5" and "10-5-4" still are maths.)
        if (LEADING_ZERO_NUMBER.containsMatchIn(s) || DATE_OR_PHONE.matches(s) || SHORT_DATE.matches(s)) return null
        val p = Parser(s)
        val v = try { p.parse() } catch (_: ParseError) { return null }
        if (p.operators == 0 || !v.isFinite()) return null
        return v
    }

    /**
     * Maps what people type to plain ASCII math: Arabic-Indic digits, `٫` (decimal), `٬` and `،` (thousands / comma),
     * `−`, `–`, `×`, `÷`, `٪`. "1,000" is a thousand; a single comma not followed by three digits is a decimal comma.
     */
    fun normalize(input: String): String {
        var s = Matching.toAsciiDigits(input)
            .replace(INVISIBLE_MARKS, "") // LRM, RLM, Arabic letter mark, tatweel
            .replace('٫', '.').replace('٬', ',').replace('،', ',')
            .replace('−', '-').replace('–', '-').replace('—', '-')
            .replace('×', '*').replace('÷', '/').replace('٪', '%')
            .replace(' ', ' ')
        while (true) {
            val t = THOUSANDS.replace(s, "$1$2")
            if (t == s) break
            s = t
        }
        return DECIMAL_COMMA.replace(s, "$1.$2")
    }

    private const val MAX_LENGTH = 200
    private const val MAX_DEPTH = 64
    private val THOUSANDS = Regex("(\\d),(\\d{3})(?!\\d)")
    private val DECIMAL_COMMA = Regex("(\\d),(\\d)")
    private val INVISIBLE_MARKS = Regex("[\\u200E\\u200F\\u061C\\u0640]")
    private val LEADING_ZERO_NUMBER = Regex("^0\\d")
    private val DATE_OR_PHONE = Regex("(0\\d+(-\\d+)+|\\d{3,}(-\\d+){2,})")
    private val SHORT_DATE = Regex("\\d{1,2}-\\d{1,2}")

    private class ParseError : Exception()
    private class Val(val v: Double, val percent: Boolean = false)

    private class Parser(private val s: String) {
        private var i = 0
        private var depth = 0
        var operators = 0
            private set

        fun parse(): Double {
            val v = expr().v
            if (peek() != END) throw ParseError()
            return v
        }

        private fun peek(): Char {
            while (i < s.length && s[i] == ' ') i++
            return if (i < s.length) s[i] else END
        }

        private fun expr(): Val {
            var l = term()
            while (true) {
                val c = peek()
                if (c != '+' && c != '-') return l
                i++; operators++
                val r = term()
                // 100 + 10% is 110: a percent on the right of + or - is a share of the left side.
                val rv = if (r.percent) l.v * r.v else r.v
                l = Val(if (c == '+') l.v + rv else l.v - rv)
            }
        }

        private fun term(): Val {
            var l = unary()
            while (true) {
                val c = peek()
                val op = when {
                    c == '*' || c == 'x' || c == 'X' -> { i++; '*' }
                    c == '/' -> { i++; '/' }
                    c == '%' && operandFollows(i + 1) -> { i++; '%' }
                    c == '(' -> '*' // 2(3+1)
                    else -> return l
                }
                operators++
                val r = unary()
                l = Val(
                    when (op) {
                        '*' -> l.v * r.v
                        '/' -> { if (r.v == 0.0) throw ParseError(); l.v / r.v }
                        else -> { if (r.v == 0.0) throw ParseError(); l.v % r.v }
                    }
                )
            }
        }

        private fun unary(): Val {
            when (peek()) {
                '-' -> { i++; return Val(-nested { unary() }.v) }
                '+' -> { i++; return nested { unary() } }
            }
            return power()
        }

        private fun power(): Val {
            val base = postfix()
            if (peek() != '^') return base
            i++; operators++
            val exponent = nested { unary() }
            return Val(base.v.pow(exponent.v))
        }

        private fun postfix(): Val {
            var v = atom()
            while (peek() == '%' && !operandFollows(i + 1)) {
                i++; operators++
                v = Val(v.v / 100, percent = true)
            }
            return v
        }

        private fun atom(): Val {
            val c = peek()
            if (c == '(') {
                i++
                val v = nested { expr() }
                if (peek() != ')') throw ParseError()
                i++
                return Val(v.v)
            }
            if (c in '0'..'9' || c == '.') return number()
            throw ParseError()
        }

        private fun number(): Val {
            val start = i
            var dot = false
            while (i < s.length && (s[i] in '0'..'9' || (s[i] == '.' && !dot))) { if (s[i] == '.') dot = true; i++ }
            val text = s.substring(start, i)
            if (text == ".") throw ParseError()
            return Val(text.toDouble())
        }

        /** Is the next thing after [from] the start of an operand (so `%` there means modulo)? */
        private fun operandFollows(from: Int): Boolean {
            var j = from
            while (j < s.length && s[j] == ' ') j++
            return j < s.length && (s[j] in '0'..'9' || s[j] == '.' || s[j] == '(')
        }

        private inline fun <T> nested(block: () -> T): T {
            if (++depth > MAX_DEPTH) throw ParseError()
            try { return block() } finally { depth-- }
        }

        companion object { const val END = '\u0000' }
    }
}

/** Number formatting for answers: Western digits, thousands separators, no float noise (0.1 + 0.2 is 0.3). */
object Numbers {
    /**
     * [v] with at most [maxDecimals] decimals (trailing zeros dropped down to [minDecimals]), rounded half up and
     * to 15 significant digits first. Very large or very small values use scientific notation.
     */
    fun format(v: Double, maxDecimals: Int = 10, minDecimals: Int = 0, grouped: Boolean = true): String {
        if (!v.isFinite()) return v.toString()
        val abs = kotlin.math.abs(v)
        if (abs >= 1e15 || (abs != 0.0 && abs < 1e-9)) return String.format(java.util.Locale.US, "%.6e", v)
        var bd = BigDecimal(v).round(MathContext(15, RoundingMode.HALF_UP)).setScale(maxDecimals, RoundingMode.HALF_UP)
        bd = bd.stripTrailingZeros()
        if (bd.scale() < minDecimals) bd = bd.setScale(minDecimals)
        if (bd.signum() == 0) bd = BigDecimal.ZERO.setScale(minDecimals)
        val plain = bd.toPlainString()
        if (!grouped) return plain
        val neg = plain.startsWith("-")
        val body = if (neg) plain.substring(1) else plain
        val dot = body.indexOf('.')
        val int = if (dot < 0) body else body.substring(0, dot)
        val frac = if (dot < 0) "" else body.substring(dot)
        val g = int.reversed().chunked(3).joinToString(",").reversed()
        return (if (neg) "-" else "") + g + frac
    }
}
