package app.sakin.launcher.search

import app.sakin.launcher.apps.normalizeForSearch

/** An inline answer: [title] is the big text, [subtitle] says what it answers, [copy] is what a tap copies. */
data class Answer(val title: String, val subtitle: String, val copy: String)

/**
 * The USD to EGP rate Expenses keeps, and the day it was fetched ("2026-12-10"). [day] is null when it has never been
 * fetched, so [value] is only the built-in default.
 */
data class Rate(val value: Double, val day: String?) {
    /** "1 USD = 54.07 EGP · 2026-12-10", or "... · approx." when the rate was never fetched. */
    val label: String get() = "1 USD = ${Numbers.format(value, 2, 2)} EGP · ${day ?: "approx."}"
}

/** The Answer for a query: a calculation, else a unit or currency conversion, else null. Pure. */
object Answers {
    fun of(query: String, rate: Rate): Answer? {
        Calculator.evaluate(query)?.let { v ->
            return Answer(Numbers.format(v), query.trim(), Numbers.format(v, grouped = false))
        }
        return Conversions.convert(query, rate)
    }
}

/**
 * Unit and currency conversions typed the way people say them: "100 usd", "100 usd to egp", "50 km in mi",
 * "egp to usd", "30 c to f", "5 كيلو", "100 دولار الى جنيه".
 *
 * Currency is USD <-> EGP only, at the rate Expenses already keeps (the app has no source for any other currency).
 */
object Conversions {
    private enum class Kind { CURRENCY, LENGTH, WEIGHT, TEMPERATURE }

    /** [factor]: how many metres / grams one unit is (length and weight only). */
    private class U(val code: String, val kind: Kind, val factor: Double = 1.0)

    private val usd = U("USD", Kind.CURRENCY)
    private val egp = U("EGP", Kind.CURRENCY)
    private val km = U("km", Kind.LENGTH, 1000.0)
    private val m = U("m", Kind.LENGTH)
    private val cm = U("cm", Kind.LENGTH, 0.01)
    private val mi = U("mi", Kind.LENGTH, 1609.344)
    private val ft = U("ft", Kind.LENGTH, 0.3048)
    private val inch = U("in", Kind.LENGTH, 0.0254)
    private val kg = U("kg", Kind.WEIGHT, 1000.0)
    private val g = U("g", Kind.WEIGHT)
    private val lb = U("lb", Kind.WEIGHT, 453.59237)
    private val oz = U("oz", Kind.WEIGHT, 28.349523125)
    private val c = U("°C", Kind.TEMPERATURE)
    private val f = U("°F", Kind.TEMPERATURE)

    /** Words to units. Arabic words are written naturally and normalized the same way the query is. */
    private val aliases: Map<String, U> = buildMap {
        fun add(u: U, vararg words: String) = words.forEach { put(normalizeForSearch(it), u) }
        add(usd, "usd", "dollar", "dollars", "\$", "دولار", "دولارات", "دولارا")
        // "pound" is the Egyptian pound here; the weight is only "lb" or "lbs".
        add(egp, "egp", "le", "l.e", "pound", "pounds", "جنيه", "جنية", "جنيها", "جنيهات")
        add(km, "km", "kms", "kilometer", "kilometers", "kilometre", "kilometres", "كيلومتر", "كم")
        add(m, "m", "meter", "meters", "metre", "metres", "متر", "امتار")
        add(cm, "cm", "centimeter", "centimeters", "سم", "سنتيمتر", "سنتي")
        add(mi, "mi", "mile", "miles", "ميل", "اميال")
        add(ft, "ft", "foot", "feet", "قدم")
        add(inch, "in", "inch", "inches", "انش", "بوصة", "بوصه")
        add(kg, "kg", "kgs", "kilo", "kilos", "kilogram", "kilograms", "كيلو", "كيلوجرام", "كيلوغرام", "كجم")
        add(g, "g", "gram", "grams", "gm", "جرام", "غرام", "جم")
        add(lb, "lb", "lbs")
        add(oz, "oz", "ounce", "ounces", "اونصة", "اوقية")
        add(c, "c", "°c", "celsius", "centigrade", "مئوية", "درجة مئوية")
        add(f, "f", "°f", "fahrenheit", "فهرنهايت")
    }

    /** Where "5 km" goes when no target is given. */
    private val defaultTarget: Map<U, U> = mapOf(
        usd to egp, egp to usd, km to mi, mi to km, m to ft, ft to m, cm to inch, inch to cm,
        kg to lb, lb to kg, g to oz, oz to g, c to f, f to c,
    )

    private val connectors = setOf("to", "in", "into", "as", "الي", "ب")
    private val numberPrefix = Regex("^([-+]?(?:\\d+\\.?\\d*|\\.\\d+))?\\s*(.*)$")

    fun convert(query: String, rate: Rate): Answer? {
        val usdRate = rate.value
        if (query.length > 80) return null
        val s = normalizeForSearch(Calculator.normalize(query)).trim()
            .replace("->", " to ").replace("=>", " to ").replace("→", " to ").replace("=", " to ")
        val match = numberPrefix.matchEntire(s) ?: return null
        val number = match.groupValues[1].takeIf { it.isNotEmpty() }?.toDoubleOrNull()
        val words = match.groupValues[2].split(Regex("\\s+")).filter { it.isNotEmpty() }
        val (from, to) = when (words.size) {
            1 -> (aliases[words[0]] ?: return null).let { it to null }
            3 -> if (words[1] in connectors) (aliases[words[0]] ?: return null) to (aliases[words[2]] ?: return null) else return null
            else -> return null
        }
        // "usd" alone is just a word; it needs a number, or a target to say it is a question.
        if (number == null && to == null) return null
        val target = to ?: defaultTarget[from] ?: return null
        if (target.kind != from.kind || target === from) return null
        val v = number ?: 1.0
        val out = when (from.kind) {
            Kind.CURRENCY -> {
                if (usdRate <= 0 || !usdRate.isFinite()) return null
                if (from === usd) v * usdRate else v / usdRate
            }
            Kind.LENGTH, Kind.WEIGHT -> v * from.factor / target.factor
            Kind.TEMPERATURE -> if (from === c) v * 9 / 5 + 32 else (v - 32) * 5 / 9
        }
        if (!out.isFinite()) return null
        val currency = from.kind == Kind.CURRENCY
        val title = if (currency) Numbers.format(out, 2, 2) else Numbers.format(out, 4)
        val copy = if (currency) Numbers.format(out, 2, 2, grouped = false) else Numbers.format(out, 4, grouped = false)
        val from1 = Numbers.format(v, if (currency) 2 else 6, if (currency) 0 else 0)
        val sub = "$from1 ${from.code} to ${target.code}" +
            if (currency) "  ·  ${rate.label}" else ""
        return Answer("$title ${target.code}", sub, copy)
    }
}
