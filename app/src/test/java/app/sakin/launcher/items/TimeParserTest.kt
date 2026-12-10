package app.sakin.launcher.items

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Now" is Thursday 2026-12-10 09:00 UTC unless a test says otherwise. */
class TimeParserTest {

    private val zone = ZoneId.of("UTC")
    private fun ms(day: Int, h: Int, m: Int = 0, month: Int = 12) =
        ZonedDateTime.of(2026, month, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private val now = ms(10, 9)

    private fun due(text: String, at: Long = now) = TimeParser.parse(text, at, zone).dueAt

    private fun check(text: String, expected: Long, at: Long = now) = assertEquals(text, expected, due(text, at))

    // ---- English phrases from the plan

    @Test fun tomorrow10am() = check("tomorrow 10am", ms(11, 10))
    @Test fun today5pm() = check("today 5pm", ms(10, 17))
    @Test fun today5pmAlreadyPastRollsToTomorrow() = check("today 5pm", ms(11, 17), at = ms(10, 18))
    @Test fun atClock1430() = check("at 14:30", ms(10, 14, 30))
    @Test fun atClock1430PastRollsToTomorrow() = check("at 14:30", ms(11, 14, 30), at = ms(10, 15))
    @Test fun in2h() = check("in 2h", now + 2 * 3_600_000L)
    @Test fun in30min() = check("in 30 min", now + 30 * 60_000L)
    @Test fun inHoursWord() = check("in 2 hours", now + 2 * 3_600_000L)
    @Test fun inHalfAnHour() = check("in half an hour", now + 30 * 60_000L)
    @Test fun inAnHour() = check("in an hour", now + 3_600_000L)
    @Test fun inHourAndMinutes() = check("in 1h 30m", now + 90 * 60_000L)
    @Test fun tonightAt9() = check("tonight at 9", ms(10, 21))
    @Test fun tonightAt9AfterNineRollsToTomorrow() = check("tonight at 9", ms(11, 21), at = ms(10, 22))
    @Test fun sunday() = check("sunday", ms(13, 9))
    @Test fun nextSunday() = check("call him next sunday", ms(13, 9))
    @Test fun todayWeekdayAlreadyPastGoesNextWeek() = check("thursday", ms(17, 9))
    @Test fun todayWeekdayLaterToday() = check("thursday 10am", ms(10, 10))
    @Test fun friday3pm() = check("on friday at 3pm", ms(11, 15))

    // ---- Egyptian Arabic phrases from the plan

    @Test fun arTomorrowAt10() = check("بكرة الساعة ١٠", ms(11, 10))
    @Test fun arTodayFive() = check("النهاردة ٥", ms(10, 17))
    @Test fun arInTwoHours() = check("بعد ساعتين", now + 2 * 3_600_000L)
    @Test fun arInHalfHour() = check("بعد نص ساعة", now + 30 * 60_000L)
    @Test fun arSunday() = check("الأحد", ms(13, 9))
    @Test fun arInThreeHoursIndicDigits() = check("بعد ٣ ساعات", now + 3 * 3_600_000L)
    @Test fun arInQuarterHour() = check("بعد ربع ساعة", now + 15 * 60_000L)
    @Test fun arInHourAndHalf() = check("بعد ساعة ونص", now + 90 * 60_000L)
    @Test fun arInThirtyMinutes() = check("بعد ٣٠ دقيقة", now + 30 * 60_000L)
    @Test fun arDayAfterTomorrow() = check("بعد بكرة الساعة ٣", ms(12, 15))
    @Test fun arAfternoon() = check("بكرة ٣ العصر", ms(11, 15))
    @Test fun arMorning() = check("الساعة ١٠ الصبح", ms(10, 10))
    @Test fun arTenThirty() = check("الساعة ١٠ ونص", ms(10, 10, 30))
    @Test fun arQuarterToFive() = check("الساعة ٥ الا ربع", ms(10, 16, 45))
    @Test fun arFriday() = check("يوم الجمعة الساعة ٢", ms(11, 14))
    @Test fun arWednesdayNeedsArticle() = check("الأربع", ms(16, 9))
    @Test fun arTonightAt9() = check("الليلة الساعة ٩", ms(10, 21))
    @Test fun arabicIndicClock() = check("الساعة ١٤:٣٠", ms(10, 14, 30))

    // ---- Meaning of unmarked hours

    @Test fun bareHourTodayPicksNextOccurrence() = check("at 5", ms(10, 17))
    @Test fun bareHourBeforeDawn() = check("at 5", ms(10, 5), at = ms(10, 3))
    @Test fun bareHourTomorrowAfternoon() = check("tomorrow at 5", ms(11, 17))
    @Test fun bareHourTomorrowMorning() = check("tomorrow 10", ms(11, 10))
    @Test fun tomorrowMorning() = check("tomorrow morning", ms(11, 9))
    @Test fun midnightIsNextMidnight() = check("midnight", ms(11, 0))
    @Test fun noon() = check("noon", ms(10, 12))
    @Test fun inTwoDaysKeepsClock() = check("in 2 days", ms(12, 9))
    @Test fun inTwoDaysAt5pm() = check("in 2 days at 5pm", ms(12, 17))
    @Test fun dayAfterTomorrow() = check("day after tomorrow 3pm", ms(12, 15))

    // ---- Things that are not times

    // Notes that must stay Notes: a lone "today", a lone part of the day, or a greeting is not a time.
    @Test fun greetingsAndLoneDaywordsAreNotTimes() {
        listOf(
            "مسا الخير", "مساء الخير", "صباح الخير", "ليلة القدر", "اليوم كان طويل", "today I learned kotlin",
            "had dinner tonight with sara", "tonight", "الليلة", "today", "this morning", "بعد الضهر", "Good evening everyone",
        ).forEach { text ->
            assertNull(text, due(text))
            assertEquals(text, ItemKind.NOTE, TimeParser.guessKind(text, now, zone))
        }
    }
    @Test fun dayWithoutClockTimeDefaultsTo9() {
        check("call mom tomorrow", ms(11, 9))
        check("كلم ماما بكرة", ms(11, 9))
        check("pay rent on friday", ms(11, 9))
        assertEquals(ItemKind.TASK, TimeParser.guessKind("call mom tomorrow", now, zone))
        assertEquals(ItemKind.TASK, TimeParser.guessKind("كلم ماما بكرة", now, zone))
    }
    @Test fun todayWithPartOfDayIsATime() = check("today evening", ms(10, 18))

    @Test fun plainTextHasNoTime() { assertNull(due("call mom")); assertNull(due("buy 5 apples")) }
    @Test fun greetingIsNotATime() = assertNull(due("say good morning to Sara"))
    @Test fun impossibleHour() = assertNull(due("at 25"))
    @Test fun phoneNumber() = assertNull(due("call 01012345678"))
    @Test fun numberWithWordAfterDateIsNotATime() = check("tomorrow 10 apples", ms(11, 9))
    @Test fun blank() = assertNull(due("   "))

    // ---- Part of the day only counts next to the time

    @Test fun greetingBeforeBareHour() = check("Good morning! call Ahmed at 5", ms(10, 17))
    @Test fun greetingBeforeBareHourAfterFivePm() = check("Good morning! call Ahmed at 5", ms(11, 5), at = ms(10, 18))
    @Test fun podFarFromTimeIsIgnored() = check("الصبح كلم احمد الساعة ٥", ms(10, 17))
    @Test fun podNextToTimeIsUsed() {
        check("tomorrow morning at 5", ms(11, 5))
        check("الصبح الساعة ٥", ms(11, 5))
        check("at 5 in the morning", ms(11, 5))
    }

    // ---- Bare hour after a date

    @Test fun bareHourBeforeWords() {
        check("tomorrow 10 call mom", ms(11, 10))
        check("بكره ١٠ كلم ماما", ms(11, 10))
        check("بكرة ٣ العصر كلم ماما", ms(11, 15))
    }
    @Test fun countsAfterDateAreNotTimes() {
        check("tomorrow 3 apples", ms(11, 9))
        check("tomorrow 10 tickets", ms(11, 9))
        check("بكرة ٣ كيلو", ms(11, 9))
        check("بكرة ٢ علب لبن", ms(11, 9))
        check("tomorrow 15 call mom", ms(11, 9)) // 13+ only counts when nothing follows
        check("tomorrow 15", ms(11, 15))
    }

    // ---- Unmarked hours late in the evening

    private val at22 = ms(10, 22)
    @Test fun lateEveningBareOneIsNextOne() = check("at 1", ms(11, 1), at = at22)
    @Test fun lateEveningBareFiveIsNextFive() = check("at 5", ms(11, 5), at = at22)
    @Test fun lateEveningBareElevenIsTonight() = check("at 11", ms(10, 23), at = at22)
    @Test fun namedDayStillMeansAfternoonForSmallHours() {
        check("tomorrow at 5", ms(11, 17), at = at22)
        check("tomorrow 1", ms(11, 13), at = at22)
        check("tomorrow 10", ms(11, 10), at = at22)
    }

    // ---- Between midnight and 04:00 "tomorrow" is the coming daytime of today

    private val fri0030 = ms(11, 0, 30)
    @Test fun tomorrowAfterMidnightMeansToday() {
        check("tomorrow 10am", ms(11, 10), at = fri0030)
        check("بكرة ١٠", ms(11, 10), at = fri0030)
        check("tomorrow", ms(11, 9), at = fri0030)
        check("tomorrow 5", ms(11, 17), at = fri0030)
        check("tomorrow 10am", ms(11, 10), at = ms(11, 3, 59))
    }
    @Test fun tomorrowFromFourOClockIsTomorrow() = check("tomorrow 10am", ms(12, 10), at = ms(11, 4))
    @Test fun dayAfterTomorrowIsNotShifted() = check("day after tomorrow 3pm", ms(13, 15), at = fri0030)
    @Test fun inTwoDaysIsNotShifted() = check("in 2 days", ms(13, 0, 30), at = fri0030)

    // ---- Egyptian Arabic and decimals

    @Test fun arSundayForms() {
        check("يوم الحد", ms(13, 9))
        check("يوم الأحد الساعة ٣", ms(13, 15))
        check("الحد الجاي", ms(13, 9))
        check("الحد الجاي", ms(20, 9), at = ms(13, 9)) // on a Sunday, "next" is a week away
    }
    @Test fun alHaddIsNotSunday() = assertNull(due("الحد الاقصى للسحب"))
    @Test fun arAfternoonWord() {
        check("بكرة بعد الضهر", ms(11, 15))
        check("بكرة بعد الظهر", ms(11, 15))
        check("الساعة ٣ بعد الضهر", ms(10, 15))
        check("بكرة الساعة ١٢ بعد الضهر", ms(11, 12))
    }
    @Test fun decimalClock() {
        check("at 5.30", ms(10, 17, 30))
        check("5.30pm", ms(10, 17, 30))
        check("meet at 9.15", ms(10, 9, 15))
        check("5.30 am", ms(11, 5, 30))
    }
    @Test fun decimalsAreNotTimes() {
        assertNull(due("paid 5.30 for coffee"))
        assertNull(due("version 1.20 is out"))
    }
    @Test fun arNumberWordDurations() {
        check("بعد عشرين دقيقة", now + 20 * 60_000L)
        check("بعد خمسة وعشرين دقيقة", now + 25 * 60_000L)
        check("بعد ستين دقيقة", now + 60 * 60_000L)
        check("بعد تلاتين دقيقة", now + 30 * 60_000L)
        check("بعد اتناشر ساعة", now + 12 * 3_600_000L)
        check("بعد خمستاشر دقيقة", now + 15 * 60_000L)
        check("بعد عشر دقايق", now + 10 * 60_000L)
        check("بعد ربع ساعة", now + 15 * 60_000L)
    }
    @Test fun arMeemIsPmOnlyAsAClockTime() {
        assertNull(due("اشتري ٣ م قماش"))
        assertNull(due("اشتري ٣م قماش"))
        check("الساعة ٥ م", ms(10, 17))
        check("الساعة ٥ م", ms(11, 17), at = ms(10, 18))
        check("كلم احمد ٥م", ms(10, 17))
        check("بكرة ٥:٣٠ م", ms(11, 17, 30))
        check("بكرة ٩ ص", ms(11, 9))
        check("الساعة ٣ م قماش", ms(10, 15)) // the م is not PM here, but "الساعة ٣" is still a time
    }
    @Test fun englishWeekdayAbbreviations() {
        check("mon", ms(14, 9))
        check("call tue 3pm", ms(15, 15))
        check("wed", ms(16, 9))
        check("thu", ms(17, 9))
        check("fri 3pm", ms(11, 15))
        check("on sat 10am", ms(12, 10))
        check("next sun", ms(13, 9))
    }
    @Test fun satAndSunAreOrdinaryWordsWithoutOn() {
        assertNull(due("the dog sat down"))
        assertNull(due("the sun is hot"))
    }

    // ---- Cairo, and clocks changing (Egypt moves forward on 2026-04-24 and back on 2026-10-29)

    private val cairo = ZoneId.of("Africa/Cairo")
    private fun cairoMs(month: Int, day: Int, h: Int, m: Int = 0) =
        ZonedDateTime.of(2026, month, day, h, m, 0, 0, cairo).toInstant().toEpochMilli()
    private fun checkCairo(text: String, expected: Long, at: Long) =
        assertEquals(text, expected, TimeParser.parse(text, at, cairo).dueAt)

    @Test fun cairoZoneDataHasDst() {
        // Guards the tests below: if the JDK's tz data had no Egyptian DST they would pass for the wrong reason.
        assertEquals(2 * 3600, cairo.rules.getOffset(java.time.Instant.ofEpochMilli(cairoMs(4, 23, 10))).totalSeconds)
        assertEquals(3 * 3600, cairo.rules.getOffset(java.time.Instant.ofEpochMilli(cairoMs(4, 25, 10))).totalSeconds)
    }
    @Test fun cairoTomorrowAcrossSpringForward() {
        val at = cairoMs(4, 23, 10)
        checkCairo("tomorrow 10am", cairoMs(4, 24, 10), at)
        checkCairo("بكرة الساعة ١٠", cairoMs(4, 24, 10), at)
        checkCairo("tomorrow", cairoMs(4, 24, 9), at)
    }
    @Test fun cairoDaysAcrossSpringForwardKeepTheClock() {
        val at = cairoMs(4, 23, 10)
        checkCairo("in 2 days", cairoMs(4, 25, 10), at)
        checkCairo("بعد يومين", cairoMs(4, 25, 10), at)
        checkCairo("in 1 day", cairoMs(4, 24, 10), at)
        checkCairo("in 24h", at + 24 * 3_600_000L, at) // hours are exact, so the wall clock moves
    }
    @Test fun cairoTomorrowAcrossFallBack() {
        val at = cairoMs(10, 29, 10)
        checkCairo("tomorrow 10am", cairoMs(10, 30, 10), at)
        checkCairo("friday at 3pm", cairoMs(10, 30, 15), at)
    }
    @Test fun cairoLateNightTomorrowOnTheSpringForwardDay() {
        // 00:30 the night before the change; still before 04:00, so "tomorrow" is the coming daytime of today.
        checkCairo("tomorrow 10am", cairoMs(4, 23, 10), cairoMs(4, 23, 0, 30))
        // 01:30 on the day itself (the clock jumped from 00:00 to 01:00).
        checkCairo("tomorrow 10am", cairoMs(4, 24, 10), cairoMs(4, 24, 1, 30))
    }

    // ---- Ranges and stripping

    @Test fun rangeCoversWholePhrase() {
        val text = "Call mom tomorrow at 10am please"
        val p = TimeParser.parse(text, now, zone)
        assertEquals("tomorrow at 10am", text.substring(p.matchedRange!!))
        assertEquals("Call mom please", TimeParser.stripPhrase(text, p))
    }

    @Test fun rangeIncludesLeadingAt() {
        val text = "Meet Sam at 5pm"
        val p = TimeParser.parse(text, now, zone)
        assertEquals("at 5pm", text.substring(p.matchedRange!!))
        assertEquals("Meet Sam", TimeParser.stripPhrase(text, p))
    }

    @Test fun arabicRangeWithIndicDigits() {
        val text = "كلم ماما بكرة الساعة ١٠"
        val p = TimeParser.parse(text, now, zone)
        assertEquals("بكرة الساعة ١٠", text.substring(p.matchedRange!!))
        assertEquals("كلم ماما", TimeParser.stripPhrase(text, p))
    }

    @Test fun distantDateAndTimeAreBothUsed() {
        val text = "tomorrow call the bank about the card at 5pm"
        val p = TimeParser.parse(text, now, zone)
        assertEquals(ms(11, 17), p.dueAt)
        assertEquals(listOf("tomorrow", "at 5pm"), p.pieces.map { text.substring(it) })
    }

    @Test fun stripKeepsTextIfNothingWouldBeLeft() {
        val p = TimeParser.parse("tomorrow 10am", now, zone)
        assertEquals("tomorrow 10am", TimeParser.stripPhrase("tomorrow 10am", p))
    }

    @Test fun durationRange() {
        val text = "stretch in 30 min"
        assertEquals("in 30 min", text.substring(TimeParser.parse(text, now, zone).matchedRange!!))
    }

    // ---- Kind guessing

    @Test fun kindFromPrefix() {
        assertEquals(ItemKind.TASK, TimeParser.guessKind("todo buy milk", now, zone))
        assertEquals(ItemKind.TASK, TimeParser.guessKind("TODO: buy milk", now, zone))
        assertEquals(ItemKind.TASK, TimeParser.guessKind("[] buy milk", now, zone))
        assertEquals(ItemKind.TASK, TimeParser.guessKind("- [ ] buy milk", now, zone))
        assertEquals(ItemKind.TASK, TimeParser.guessKind("[ ] buy milk", now, zone))
    }

    @Test fun kindFromTime() {
        assertEquals(ItemKind.TASK, TimeParser.guessKind("call mom at 5pm", now, zone))
        assertEquals(ItemKind.TASK, TimeParser.guessKind("اتصل بماما بكرة الساعة ١٠", now, zone))
    }

    @Test fun otherwiseNote() {
        assertEquals(ItemKind.NOTE, TimeParser.guessKind("great idea for the logo", now, zone))
        assertEquals(ItemKind.NOTE, TimeParser.guessKind("todolist app idea", now, zone))
    }
}
