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
    @Test fun tonight() = check("tonight", ms(10, 21))
    @Test fun tonightAfterNineRollsToTomorrow() = check("tonight", ms(11, 21), at = ms(10, 22))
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
    @Test fun arTonight() = check("الليلة", ms(10, 21))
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

    @Test fun plainTextHasNoTime() { assertNull(due("call mom")); assertNull(due("buy 5 apples")) }
    @Test fun greetingIsNotATime() = assertNull(due("say good morning to Sara"))
    @Test fun impossibleHour() = assertNull(due("at 25"))
    @Test fun phoneNumber() = assertNull(due("call 01012345678"))
    @Test fun numberWithWordAfterDateIsNotATime() = check("tomorrow 10 apples", ms(11, 9))
    @Test fun blank() = assertNull(due("   "))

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
