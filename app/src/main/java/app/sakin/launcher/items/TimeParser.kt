package app.sakin.launcher.items

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.regex.Pattern

/**
 * Finds a time in free text, for English and Egyptian Arabic (Western and Arabic-Indic digits).
 * Rules only, no model, and pure Kotlin so it runs in plain JVM unit tests. Times in the past roll
 * forward to the next occurrence. The text itself is never changed; [Parsed] only says where the time
 * phrase is, so the UI can highlight it and (if the owner agrees) [stripPhrase] can remove it.
 */
object TimeParser {

    /**
     * [dueAt] is epoch millis, or null when the text has no time.
     * [pieces] are the ranges (in the original text) that make up the time phrase: usually one, e.g.
     * "tomorrow at 10am", or two when date and time are far apart ("tomorrow ... at 5pm").
     * [matchedRange] is the first of them.
     */
    data class Parsed(val dueAt: Long?, val matchedRange: IntRange?, val pieces: List<IntRange> = listOfNotNull(matchedRange))

    private val NONE = Parsed(null, null, emptyList())

    fun parse(text: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): Parsed {
        if (text.isBlank()) return NONE
        val t = normalize(text)
        val zdt = Instant.ofEpochMilli(now).atZone(zone)
        val today = zdt.toLocalDate()

        val dur = findDuration(t)
        if (dur != null && dur.ms != null) return Parsed(now + dur.ms, dur.range)

        // Time of day: an explicit time, or a bare number right after a date word ("النهاردة ٥").
        val date = (listOfNotNull(dur?.let { DatePiece(it.range, offset = it.days, fromDuration = true) }) + findDates(t))
            .minByOrNull { it.range.first }
        val time = findTimes(t).firstOrNull { it.range.first !in (date?.range ?: IntRange.EMPTY) }
            ?: date?.let { bareAfter(t, it.range.last + 1) }
        // A part of the day alone ("tonight", "مساء الخير") or a greeting is not a time. With a time it only
        // counts when it sits right next to it (only connectors between); without one, right next to the date.
        if (date == null && time == null) return NONE
        val anchor = time?.range ?: date!!.range
        val pod = findPods(t).firstOrNull { p ->
            !overlaps(p.range, anchor) && (date == null || !overlaps(p.range, date.range)) && adjacent(t, p.range, anchor)
        }
        // "today" / "اليوم" on its own is not a time ("today I learned kotlin").
        if (time == null && pod == null && date!!.todayWord) return NONE

        // "in 2 days" without a time of day keeps the current clock time.
        if (date?.fromDuration == true && time == null && pod == null) {
            return Parsed(zdt.plusDays(date.offset!!.toLong()).toInstant().toEpochMilli(), date.range)
        }

        // Candidate times of day on the chosen date.
        var ambiguous = false
        val cands: List<LocalTime> = when {
            time != null && (time.definitive || time.hour !in 1..12) ->
                listOf(LocalTime.of(time.hour % 24, time.minute))
            time != null && pod != null -> listOf(LocalTime.of(pod.pod.convert(time.hour), time.minute))
            time != null -> { ambiguous = true; listOf(LocalTime.of(time.hour % 12, time.minute), LocalTime.of(time.hour % 12 + 12, time.minute)) }
            pod != null -> listOf(LocalTime.of(pod.pod.defaultHour, 0))
            else -> listOf(LocalTime.of(9, 0)) // a day with no clock time: 09:00
        }

        // Between 00:00 and 03:59 "tomorrow" still means the coming daytime of the current date.
        val lateNight = date?.tomorrowWord == true && zdt.hour < LATE_NIGHT_END_HOUR
        val (base, step) = when {
            date?.offset != null -> today.plusDays(if (lateNight) 0L else date.offset.toLong()) to 1L
            date?.dow != null -> {
                var days = (date.dow.value - today.dayOfWeek.value + 7) % 7
                if (date.strictNext && days == 0) days = 7
                today.plusDays(days.toLong()) to 7L
            }
            else -> today to 1L
        }

        val pieces = mergedPieces(t, listOfNotNull(date?.range, time?.range, pod?.range))
        var d: LocalDate = base
        repeat(4) {
            // A bare "5" on a day the owner named is read as people mean it (afternoon for 1–6, morning for
            // 7–11). With no day named, or on today, it is whichever of AM/PM comes next ("at 5" at 22:00 is 05:00).
            val cs = if (ambiguous && date != null && (d.isAfter(today) || lateNight)) listOf(heuristic(cands[0])) else cands
            cs.map { d.atTime(it).atZone(zone).toInstant().toEpochMilli() }.sorted().firstOrNull { it > now }
                ?.let { return Parsed(it, pieces.first(), pieces) }
            d = d.plusDays(step)
        }
        return NONE
    }

    /** A Task if it starts with `todo`, `[]` or `- [ ]`, or contains a time; otherwise a Note. */
    fun guessKind(text: String, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): ItemKind {
        if (TASK_PREFIX.matcher(text.trimStart()).find()) return ItemKind.TASK
        return if (parse(text, now, zone).dueAt != null) ItemKind.TASK else ItemKind.NOTE
    }

    /** [text] without the time phrase (and the spaces it leaves); the original if nothing would be left. */
    fun stripPhrase(text: String, parsed: Parsed): String {
        if (parsed.pieces.isEmpty()) return text
        val sb = StringBuilder(text)
        parsed.pieces.sortedByDescending { it.first }.forEach { if (it.last < sb.length) sb.delete(it.first, it.last + 1) }
        val out = sb.toString().replace(Regex("\\s{2,}"), " ").trim().trim(',', '،', '-', ':').trim()
        return out.ifBlank { text }
    }

    // ---------------------------------------------------------------- normalising

    /** Same length as the input (so match ranges stay valid): lower case, Latin digits, folded Arabic letters. */
    private fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) sb.append(
            when (ch) {
                in '٠'..'٩' -> '0' + (ch - '٠')
                in '۰'..'۹' -> '0' + (ch - '۰')
                '٫' -> '.'
                'أ', 'إ', 'آ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                else -> ch.lowercaseChar()
            }
        )
        return sb.toString()
    }

    // ---------------------------------------------------------------- patterns

    private const val BEG = """(?<![\p{L}\p{N}])"""
    private const val END = """(?![\p{L}\p{N}])"""

    private const val POD_EN = """(?:(?:in\s+the\s+|at\s+|this\s+)?(?:morning|afternoon|evening|night)|tonight)"""
    private const val POD_AR = """(?:بعد\s+(?:ال)?(?:ضهر|ظهر)|ب?(?:ال)?(?:صبح|فجر|ضهر|ظهر|عصر|مغرب|مسا|ليله|ليل)|مساء|صباحا|ظهرا|ضهرا|عصرا|ليلا|فجرا)"""
    private const val POD = "(?:$POD_EN|$POD_AR)"
    private const val POD_TAIL = """(?:\s*(?<pod>$POD)$END)?"""

    private const val SUFFIX = """(?:\s*(?<suf>و\s*نص|و\s*نصف|و\s*ربع|و\s*تلت|الا\s+ربع|الا\s+تلت)$END)?"""
    private const val NOT_NUMBER_CONTINUES = """(?!\d)(?![:.]\d)(?![/%])"""
    /** Arabic "ص"/"م" are only AM/PM when no word follows them; otherwise "٣ م قماش" (3 m of cloth) would be 3 PM. */
    private const val NO_WORD_AFTER = """(?!\s+\p{L})"""

    private val TIME: Pattern = Pattern.compile(
        BEG + """(?<cue>(?:at|@|by|around|الساعه|ساعه|عند)\s*)?""" +
            """(?:(?<h1>\d{1,2})(?<sep>[:.])(?<m1>\d{2})(?!\d)(?![.]\d)""" +
            """(?:\s*(?:(?<ap1>a\.?m\.?|p\.?m\.?)$END|(?<ap1a>ص|م)$END$NO_WORD_AFTER))?""" +
            """|(?<h2>\d{1,2})(?:\s*(?<ap2>a\.?m\.?|p\.?m\.?)$END|(?<ap2a>ص|م)$END$NO_WORD_AFTER|\s+(?<ap2s>ص|م)$END$NO_WORD_AFTER)""" +
            """|(?<h3>\d{1,2})$NOT_NUMBER_CONTINUES""" +
            """|(?<w>noon|midday|midnight)$END)""" +
            SUFFIX + POD_TAIL
    )

    private val BARE_AFTER_DATE: Pattern = Pattern.compile(
        """\s*(?:(?:at|@|الساعه)\s*)?(?<h>\d{1,2})$NOT_NUMBER_CONTINUES""" + SUFFIX + POD_TAIL
    )

    private val POD_ONLY: Pattern = Pattern.compile(BEG + "(?<pod>$POD)" + END)

    private const val WD_EN = """(?:(?:on|by)\s+)?(?:(?<nx>next|this|coming)\s+)?(?<wd>sunday|monday|tuesday|wednesday|thursday|friday|saturday|mon|tues?|weds?|thu|thurs?|fri|sat|sun)"""
    // Arabic weekdays need "ال" or "يوم", because bare "اربع"/"تلات" also mean the numbers 4 and 3.
    // "الحد" alone also means "the limit", so Sunday as "حد" needs "يوم" in front or "الجاي" behind.
    private const val NEXT_AR = """(?:الجاي|الجايه|القادم|اللي\s+جاي)"""
    private const val WD_AR = """(?:(?:يوم\s+(?:ال)?|ال)(?<wa>احد|اثنين|اتنين|ثلاثاء|ثلاثا|تلات|اربعاء|اربعا|اربع|خميس|جمعه|سبت)""" +
        """|يوم\s+(?:ال)?(?<wb>حد)|ال(?<wc>حد)(?=\s+$NEXT_AR$END))(?:\s+(?<nxa>$NEXT_AR))?"""
    private const val REL = """(?:(?:on|by|at)\s+)?(?<rel>day\s+after\s+tomorrow|tomorrow|tmrw|tmr|today|بعد\s+بكره|بعد\s+بكرا|بعد\s+غد|بكره|بكرا|غدا|النهارده|انهارده|النهاردا|اليوم)"""
    private val DATE: Pattern = Pattern.compile("$BEG(?:$REL|$WD_EN|$WD_AR)$END")

    // Number words up to 60 (11–19 in Egyptian and formal forms, tens, and "خمسة وعشرين" style compounds).
    private const val NW_UNIT = """(?:واحد|احد|اتنين|اثنين|تلاته?|ثلاثه?|اربعه?|خمسه?|سته?|سبعه?|تمانيه?|ثمانيه?|تمن|ثمان|تسعه?|عشره?)"""
    private const val NW_TEEN = """(?:حداشر|احداشر|اتناشر|اثناشر|تلتاشر|تلاتاشر|اربعتاشر|خمستاشر|ستاشر|سبعتاشر|تمنتاشر|تمانتاشر|تسعتاشر|""" +
        """(?:احد|اثنا|اثنين|ثلاثه|اربعه|خمسه|سته|سبعه|ثمانيه|تسعه)\s+عشر)"""
    private const val NW_TENS = """(?:عشرين|ثلاثين|تلاتين|اربعين|خمسين|ستين)"""
    private const val NUM_WORDS_AR = """(?:$NW_UNIT\s+و\s*$NW_TENS|$NW_TEEN|$NW_TENS|$NW_UNIT)"""
    private val DURATION_EN: Pattern = Pattern.compile(
        BEG + """(?:in|after)\s+(?<n>\d+(?:\.\d+)?|half\s+an?|half|a\s+couple\s+of|couple\s+of|an?|one|two|three|four|five|six|seven|eight|nine|ten)\s*""" +
            """(?<u>seconds?|secs?|minutes?|mins?|hours?|hrs?|days?|weeks?|[mhdw])""" +
            """(?:\s*(?:and\s+)?(?<n2>\d+)\s*(?:minutes?|mins?|m)(?![\p{L}\p{N}]))?""" + END
    )
    private val DURATION_AR: Pattern = Pattern.compile(
        BEG + """(?:بعد|كمان|خلال)\s+(?:(?<fr>نص|نصف|ربع|تلت|ثلث)\s+|(?<n>\d+(?:\.\d+)?)\s*|(?<w>$NUM_WORDS_AR)\s+)?""" +
            """(?<u>ساعتين|ساعه|ساعات|دقيقتين|دقيقه|دقايق|دقائق|يومين|يوم|ايام|اسبوعين|اسبوع|اسابيع)""" +
            """(?:\s*و\s*(?<ex>نص|نصف|ربع|تلت|ثلث))?""" + END
    )

    private val TASK_PREFIX: Pattern = Pattern.compile("""^(?:(?:todo|to-do)(?![\p{L}\p{N}])|[-*]?\s*\[\s*\])""", Pattern.CASE_INSENSITIVE)
    private val CONNECTORS: Pattern = Pattern.compile("""^(?:[\s,،.\-]|(?:and|at|on|by|the|of|in|و|في|ف|عند)(?![\p{L}\p{N}]))*$""")

    // ---------------------------------------------------------------- pieces

    private enum class Pod(val defaultHour: Int) {
        MORNING(9), FAJR(5), NOON(12), AFTERNOON(15), EVENING(18), NIGHT(21);

        /** A 12-hour clock number said together with this part of the day, as a 24-hour hour. */
        fun convert(h: Int): Int = when (this) {
            MORNING, FAJR -> if (h == 12) 0 else h
            NOON, AFTERNOON, EVENING -> if (h == 12) 12 else h + 12
            NIGHT -> when { h == 12 -> 0; h >= 6 -> h + 12; else -> h }
        }
    }

    private class DatePiece(
        val range: IntRange, val offset: Int? = null, val dow: DayOfWeek? = null,
        val strictNext: Boolean = false, val fromDuration: Boolean = false,
        val todayWord: Boolean = false, val tomorrowWord: Boolean = false,
    )
    private class TimePiece(val range: IntRange, val hour: Int, val minute: Int, val definitive: Boolean)
    private class PodPiece(val range: IntRange, val pod: Pod)
    private class Duration(val range: IntRange, val ms: Long?, val days: Int?)

    private fun podOf(s: String): Pod = when {
        s.startsWith("بعد") -> Pod.AFTERNOON // بعد الضهر
        "tonight" in s || "night" in s || "ليل" in s -> Pod.NIGHT
        "فجر" in s -> Pod.FAJR
        "morning" in s || "صبح" in s || "صباح" in s -> Pod.MORNING
        "afternoon" in s || "عصر" in s -> Pod.AFTERNOON
        "ضهر" in s || "ظهر" in s -> Pod.NOON
        else -> Pod.EVENING // evening, مسا, مساء, مغرب
    }

    private fun findPods(t: String): List<PodPiece> {
        val m = POD_ONLY.matcher(t)
        val out = mutableListOf<PodPiece>()
        while (m.find()) out += PodPiece(m.start()..m.end() - 1, podOf(m.group("pod")!!))
        return out
    }

    private fun overlaps(a: IntRange, b: IntRange) = a.first <= b.last && b.first <= a.last

    /** True when only spaces and connectors ("at", "في", commas) sit between the two ranges. */
    private fun adjacent(t: String, a: IntRange, b: IntRange): Boolean {
        val (first, second) = if (a.first <= b.first) a to b else b to a
        if (second.first <= first.last) return false
        return CONNECTORS.matcher(t.substring(first.last + 1, second.first)).matches()
    }

    private fun findDates(t: String): List<DatePiece> {
        val m = DATE.matcher(t)
        val out = mutableListOf<DatePiece>()
        while (m.find()) {
            val r = m.start()..m.end() - 1
            val rel = m.group("rel")
            val wd = m.group("wd")
            val wa = m.group("wa") ?: m.group("wb") ?: m.group("wc")
            out += when {
                rel != null -> {
                    val offset = when {
                        rel.startsWith("day after") || rel.startsWith("بعد") -> 2
                        rel == "today" || rel == "اليوم" || rel.endsWith("اردا") || rel.endsWith("ارده") -> 0
                        else -> 1
                    }
                    DatePiece(r, offset = offset, todayWord = offset == 0, tomorrowWord = offset == 1)
                }
                wd != null -> {
                    // "sat" and "sun" are also ordinary words ("he sat down"), so they need "on", "next", …
                    if ((wd == "sat" || wd == "sun") && t.substring(r) == wd) continue
                    DatePiece(r, dow = englishDay(wd), strictNext = m.group("nx") == "next")
                }
                else -> DatePiece(r, dow = arabicDay(wa!!), strictNext = m.group("nxa") != null)
            }
        }
        return out
    }

    private fun englishDay(s: String) = when (s.take(3)) {
        "sun" -> DayOfWeek.SUNDAY; "mon" -> DayOfWeek.MONDAY; "tue" -> DayOfWeek.TUESDAY; "wed" -> DayOfWeek.WEDNESDAY
        "thu" -> DayOfWeek.THURSDAY; "fri" -> DayOfWeek.FRIDAY; else -> DayOfWeek.SATURDAY
    }

    private fun arabicDay(s: String) = when {
        s == "احد" || s == "حد" -> DayOfWeek.SUNDAY
        s.startsWith("اثن") || s.startsWith("اتن") -> DayOfWeek.MONDAY
        s.startsWith("ثلاث") || s.startsWith("تلات") -> DayOfWeek.TUESDAY
        s.startsWith("اربع") -> DayOfWeek.WEDNESDAY
        s == "خميس" -> DayOfWeek.THURSDAY
        s == "جمعه" -> DayOfWeek.FRIDAY
        else -> DayOfWeek.SATURDAY
    }

    private fun findTimes(t: String): List<TimePiece> {
        val m = TIME.matcher(t)
        val out = mutableListOf<TimePiece>()
        while (m.find()) {
            val h1 = m.group("h1"); val h2 = m.group("h2"); val h3 = m.group("h3"); val w = m.group("w")
            val piece = when {
                h1 != null -> {
                    val h = h1.toInt(); val min = m.group("m1").toInt()
                    val ap = m.group("ap1") ?: m.group("ap1a")
                    // "5.30" is a time only with "at" in front or am/pm behind; otherwise it is a price or a version.
                    if (h > 24 || min > 59 || (m.group("sep") == "." && m.group("cue") == null && ap == null)) null else {
                        if (ap != null) ampm(h, min, ap) else fix(h % 24, min, h >= 13 || h == 0 || h1.startsWith("0"))
                    }
                }
                h2 != null -> {
                    // "٥ م" with a space is PM only after a time word ("الساعة ٥ م"); "٥م" may stand alone.
                    val spaced = m.group("ap2s")
                    if (spaced != null && m.group("cue") == null) null
                    else ampm(h2.toInt(), 0, m.group("ap2") ?: m.group("ap2a") ?: spaced!!)
                }
                // A bare number is only a time after a cue word ("at 5", "الساعة ١٠"); otherwise "5 apples" would be a time.
                h3 != null -> if (m.group("cue") == null || h3.toInt() > 24) null else
                    h3.toInt().let { fix(it % 24, 0, it >= 13 || it == 0) }
                else -> when (w) { "midnight" -> fix(0, 0, true); else -> fix(12, 0, true) }
            } ?: continue
            out += finish(piece, m.start()..m.end() - 1, m.group("suf"), m.group("pod"))
        }
        return out
    }

    private fun bareAfter(t: String, from: Int): TimePiece? {
        if (from >= t.length) return null
        val m = BARE_AFTER_DATE.matcher(t).region(from, t.length).useTransparentBounds(true)
        if (!m.lookingAt()) return null
        val h = m.group("h").toInt()
        if (h > 24) return null
        val suf = m.group("suf"); val pod = m.group("pod")
        // "tomorrow 10 call mom" is 10:00, but "tomorrow 3 apples" is not: when a word follows, the hour must be
        // 1–12 and the word must not be a unit or a counted thing.
        val next = NEXT_WORD.matcher(t).region(m.end(), t.length).takeIf { it.lookingAt() }?.group(1)
        if (next != null && suf == null && pod == null && (h !in 1..12 || isQuantityWord(next))) return null
        return finish(fix(h % 24, 0, h >= 13 || h == 0), from..m.end() - 1, suf, pod)
    }

    private val NEXT_WORD: Pattern = Pattern.compile("""\s*([\p{L}]+)""")

    private val QUANTITY_WORDS = setOf(
        "kg", "kgs", "kilo", "kilos", "g", "gm", "gram", "grams", "mg", "l", "ml", "liter", "liters", "litre", "litres",
        "m", "cm", "km", "mm", "meter", "meters", "metre", "metres", "pcs", "pc", "piece", "pieces", "x", "time", "times",
        "percent", "dollar", "dollars", "usd", "egp", "pound", "pounds", "euro", "euros", "bucks", "people", "person",
        "persons", "guys", "item", "items", "more", "other", "another", "of", "hour", "minute", "min", "day", "week",
        "month", "year", "pack", "box", "bag", "cup", "bottle", "slice", "egg", "kilogram", "kilograms",
        "كيلو", "كيلوجرام", "جرام", "جم", "لتر", "لترات", "حبه", "حبات", "حبتين", "قطعه", "قطع", "علبه", "علب", "كوب",
        "اكواب", "كوبايه", "كباية", "زجاجه", "زجاجات", "عبوه", "عبوات", "شخص", "اشخاص", "فرد", "افراد", "ناس", "جنيه",
        "جنيها", "دولار", "يورو", "ريال", "درهم", "مره", "مرات", "دقيقه", "دقايق", "دقائق", "ساعه", "ساعات", "يوم",
        "ايام", "اسبوع", "اسابيع", "شهر", "شهور", "سنه", "سنين", "متر", "امتار", "سم", "كيس", "اكياس", "كرتونه", "كراتين",
        "طبق", "اطباق", "رغيف", "ارغفه", "بيضه", "بيض", "تفاحه", "تفاح", "موزه", "موز", "باكو", "بوكس", "وحده", "وحدات",
        "نسخه", "نسخ", "صفحه", "صفحات", "كتاب", "كتب",
    )

    /** Units, and English plurals ("apples", "tickets"), which a bare number before them is counting. */
    private fun isQuantityWord(w: String): Boolean =
        w in QUANTITY_WORDS || (w.length > 3 && w.all { it in 'a'..'z' } && w.endsWith("s") &&
            !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is"))

    private fun fix(h: Int, m: Int, definitive: Boolean) = TimePiece(IntRange.EMPTY, h, m, definitive)

    private fun ampm(h: Int, min: Int, ap: String): TimePiece? {
        if (h !in 1..12 || min > 59) return null
        val pm = ap.startsWith("p") || ap == "م"
        return fix(if (pm) (if (h == 12) 12 else h + 12) else (if (h == 12) 0 else h), min, true)
    }

    /** Applies "و نص"/"الا ربع" style minutes and a trailing part of the day to a clock reading. */
    private fun finish(p: TimePiece, range: IntRange, suf: String?, pod: String?): TimePiece {
        var h = p.hour; var min = p.minute
        if (suf != null) {
            val s = suf.replace(Regex("\\s+"), "")
            when {
                s.startsWith("الا") -> { h = if (h == 0) 23 else if (h == 1 && !p.definitive) 12 else h - 1; min = if (s.endsWith("ربع")) 45 else 40 }
                s.endsWith("ربع") -> min = 15
                s.endsWith("تلت") -> min = 20
                else -> min = 30
            }
        }
        var def = p.definitive
        if (pod != null && !def && h in 1..12) { h = podOf(pod).convert(h); def = true }
        return TimePiece(range, h, min, def)
    }

    // ---------------------------------------------------------------- durations

    private fun findDuration(t: String): Duration? {
        var m = DURATION_EN.matcher(t)
        if (m.find()) {
            val n = m.group("n")
            val v = when {
                n[0].isDigit() -> n.toDouble()
                n.startsWith("half") -> 0.5
                n.contains("couple") -> 2.0
                else -> when (n) { "a", "an", "one" -> 1.0; "two" -> 2.0; "three" -> 3.0; "four" -> 4.0; "five" -> 5.0
                    "six" -> 6.0; "seven" -> 7.0; "eight" -> 8.0; "nine" -> 9.0; else -> 10.0 }
            }
            val u = m.group("u")
            val unit = when {
                u.startsWith("s") -> SEC
                u.startsWith("mi") || u == "m" -> MIN
                u.startsWith("h") -> HOUR
                u.startsWith("d") -> DAY
                else -> 7 * DAY
            }
            val extra = (m.group("n2")?.toLong() ?: 0L) * MIN
            return build(m.start()..m.end() - 1, v, unit, extra)
        }
        m = DURATION_AR.matcher(t)
        if (m.find()) {
            val u = m.group("u")
            val dual = u == "ساعتين" || u == "دقيقتين" || u == "يومين" || u == "اسبوعين"
            val v = when {
                m.group("fr") != null -> fraction(m.group("fr"))
                m.group("n") != null -> m.group("n").toDouble()
                m.group("w") != null -> arabicNumber(m.group("w"))
                dual -> 2.0
                else -> 1.0
            }
            val unit = when {
                u.startsWith("ساع") -> HOUR
                u.startsWith("دق") -> MIN
                u.startsWith("ي") || u == "ايام" -> DAY
                else -> 7 * DAY
            }
            val extra = m.group("ex")?.let { (fraction(it) * unit).toLong() } ?: 0L
            return build(m.start()..m.end() - 1, v, unit, extra)
        }
        return null
    }

    private fun build(range: IntRange, v: Double, unit: Long, extraMs: Long): Duration {
        val ms = (v * unit).toLong() + extraMs
        // Whole days/weeks are a date ("in 2 days at 5pm" is possible); anything shorter is exact.
        if (unit >= DAY && extraMs == 0L && v == Math.floor(v)) return Duration(range, null, (v * (unit / DAY)).toInt())
        return Duration(range, ms, null)
    }

    private fun fraction(s: String) = when (s) { "ربع" -> 0.25; "تلت", "ثلث" -> 1.0 / 3; else -> 0.5 }

    private val TENS_VALUES = mapOf("عشرين" to 20.0, "ثلاثين" to 30.0, "تلاتين" to 30.0, "اربعين" to 40.0, "خمسين" to 50.0, "ستين" to 60.0)
    private val COMPOUND = Regex("^(\\S+)\\s+و\\s*(\\S+)$")

    private fun arabicUnit(s: String) = when {
        s.startsWith("واحد") || s.startsWith("احد") || s.startsWith("حد") -> 1.0
        s.startsWith("اتن") || s.startsWith("اثن") -> 2.0
        s.startsWith("تلات") || s.startsWith("تلت") || s.startsWith("ثلاث") -> 3.0
        s.startsWith("اربع") -> 4.0
        s.startsWith("خمس") -> 5.0
        s.startsWith("ست") -> 6.0
        s.startsWith("سبع") -> 7.0
        s.startsWith("تمن") || s.startsWith("ثمن") || s.startsWith("تمان") || s.startsWith("ثمان") -> 8.0
        s.startsWith("تسع") -> 9.0
        else -> 10.0
    }

    /** Value of a matched [NUM_WORDS_AR] phrase: 1–10, 11–19, the tens up to 60, and "خمسة وعشرين". */
    private fun arabicNumber(raw: String): Double {
        val s = raw.trim().replace(Regex("\\s+"), " ")
        TENS_VALUES[s]?.let { return it }
        COMPOUND.matchEntire(s)?.let { c -> TENS_VALUES[c.groupValues[2]]?.let { return arabicUnit(c.groupValues[1]) + it } }
        if (s.contains("اشر") || s.contains(" عشر")) return 10 + arabicUnit(s)
        return arabicUnit(s)
    }

    private const val SEC = 1_000L
    private const val MIN = 60_000L
    private const val HOUR = 3_600_000L
    private const val DAY = 86_400_000L
    private const val LATE_NIGHT_END_HOUR = 4

    // ---------------------------------------------------------------- helpers

    private fun heuristic(am: LocalTime): LocalTime = when (am.hour) {
        0 -> am.withHour(12)            // "12:30" with no AM/PM is noon
        in 1..6 -> am.plusHours(12)
        else -> am
    }

    /** Joins neighbouring ranges when only spaces/connectors ("at", "و") sit between them. */
    private fun mergedPieces(t: String, ranges: List<IntRange>): List<IntRange> {
        val sorted = ranges.sortedBy { it.first }
        val out = mutableListOf<IntRange>()
        for (r in sorted) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last) continue // overlaps: already covered
            if (last != null && CONNECTORS.matcher(t.substring(last.last + 1, r.first)).matches()) out[out.size - 1] = last.first..r.last
            else out += r
        }
        return out
    }
}
