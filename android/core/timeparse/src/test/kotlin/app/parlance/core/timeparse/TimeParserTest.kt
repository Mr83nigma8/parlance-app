package app.parlance.core.timeparse

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every chat message, name and plan below is invented.
 * Fixed reference zone: America/Chicago.
 */
class TimeParserTest {

    private val chicago: ZoneId = ZoneId.of("America/Chicago")

    // Wednesday, Dec 9, 2026 at 14:00 CST (America/Chicago)
    private val refWed: ZonedDateTime = ZonedDateTime.of(2026, 12, 9, 14, 0, 0, 0, chicago)

    // Saturday, Dec 12, 2026 at 15:00 CST
    private val refSat: ZonedDateTime = ZonedDateTime.of(2026, 12, 12, 15, 0, 0, 0, chicago)

    // Sunday, Dec 13, 2026 at 11:00 CST
    private val refSun: ZonedDateTime = ZonedDateTime.of(2026, 12, 13, 11, 0, 0, 0, chicago)

    // Thursday, Dec 31, 2026 at 18:00 CST (year boundary)
    private val refDec31: ZonedDateTime = ZonedDateTime.of(2026, 12, 31, 18, 0, 0, 0, chicago)

    private fun singleMention(text: String, ref: ZonedDateTime = refWed): TimeMention {
        val mentions = TimeParser.findMentions(text, ref)
        assertEquals("Expected 1 mention in '$text', got $mentions", 1, mentions.size)
        return mentions.single()
    }

    // ---- 1. Absolute dates ----

    @Test fun parsesMonthAbbreviationAndDay() {
        val m = singleMention("Let's meet Dec 24")
        assertEquals(LocalDate.of(2026, 12, 24), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesFullMonthNameAndOrdinal() {
        val m = singleMention("Dinner on December 24th")
        assertEquals(LocalDate.of(2026, 12, 24), m.start.toLocalDate())
        assertEquals(TimePrecision.PART_OF_DAY, m.precision)
    }

    @Test fun parsesMonthWithPeriodAbbreviation() {
        val m = singleMention("Free on Dec. 20?")
        assertEquals(LocalDate.of(2026, 12, 20), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesNumericMonthSlashDay() {
        val m = singleMention("How about 12/24?")
        assertEquals(LocalDate.of(2026, 12, 24), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesNumericDateWithExplicitYear() {
        val m = singleMention("Booking for 1/15/2027")
        assertEquals(LocalDate.of(2027, 1, 15), m.start.toLocalDate())
    }

    @Test fun parsesOrdinalDayInCurrentMonth() {
        val m = singleMention("Are you around on the 24th?")
        assertEquals(LocalDate.of(2026, 12, 24), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesOrdinalDayRollingToNextMonth() {
        val m = singleMention("Let's catch up on the 5th")
        assertEquals(LocalDate.of(2027, 1, 5), m.start.toLocalDate())
    }

    @Test fun yearBoundaryDec31Jan2ResolvesToNextYear() {
        val m = singleMention("Grab coffee Jan 2?", refDec31)
        assertEquals(LocalDate.of(2027, 1, 2), m.start.toLocalDate())
    }

    @Test fun yearBoundaryDec31Numeric1Slash2ResolvesToNextYear() {
        val m = singleMention("Free 1/2?", refDec31)
        assertEquals(LocalDate.of(2027, 1, 2), m.start.toLocalDate())
    }

    @Test fun ignoresInvalidCalendarDateLikeFeb30() {
        assertTrue(TimeParser.findMentions("No such day as 2/30", refWed).isEmpty())
    }

    // ---- 2. Days & weekends ----

    @Test fun parsesBareFridayOnWednesday() {
        val m = singleMention("Coffee Friday?")
        assertEquals(LocalDate.of(2026, 12, 11), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesThisFridayOnWednesday() {
        val m = singleMention("Want to meet this Friday?")
        assertEquals(LocalDate.of(2026, 12, 11), m.start.toLocalDate())
    }

    @Test fun parsesNextFridayOnWednesday() {
        val m = singleMention("How about next Friday?")
        assertEquals(LocalDate.of(2026, 12, 18), m.start.toLocalDate())
    }

    @Test fun bareFridayOnSaturdayIsNextFridayNeverPast() {
        val m = singleMention("See you Friday", refSat)
        assertEquals(LocalDate.of(2026, 12, 18), m.start.toLocalDate())
        assertFalse(m.start.isBefore(refSat))
    }

    @Test fun bareWeekdayOnSameDayRollsNextWeekWhenAttachedTimePassed() {
        val refFriLate = ZonedDateTime.of(2026, 12, 11, 21, 0, 0, 0, chicago)
        val m = singleMention("Drinks Friday at 7pm", refFriLate)
        assertEquals(LocalDate.of(2026, 12, 18), m.start.toLocalDate())
        assertEquals(19, m.start.hour)
    }

    @Test fun parsesTonight() {
        val m = singleMention("Free tonight?")
        assertEquals(LocalDate.of(2026, 12, 9), m.start.toLocalDate())
        assertEquals(LocalTime.of(18, 0), m.start.toLocalTime())
        assertEquals(LocalTime.of(23, 0), m.end.toLocalTime())
        assertEquals(TimePrecision.PART_OF_DAY, m.precision)
    }

    @Test fun parses2nite() {
        val m = singleMention("drinks 2nite?")
        assertEquals(LocalDate.of(2026, 12, 9), m.start.toLocalDate())
        assertEquals(TimePrecision.PART_OF_DAY, m.precision)
    }

    @Test fun parsesTmrw() {
        val m = singleMention("Coffee tmrw?")
        assertEquals(LocalDate.of(2026, 12, 10), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesTomorrow() {
        val m = singleMention("Walk tomorrow?")
        assertEquals(LocalDate.of(2026, 12, 10), m.start.toLocalDate())
    }

    @Test fun parsesToday() {
        val m = singleMention("Free today?")
        assertEquals(LocalDate.of(2026, 12, 9), m.start.toLocalDate())
    }

    @Test fun parsesThisWeekendOnWednesday() {
        val m = singleMention("Any plans this weekend?")
        assertEquals(LocalDate.of(2026, 12, 12), m.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 14), m.end.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesNextWeekendOnWednesday() {
        val m = singleMention("Let's do next weekend")
        assertEquals(LocalDate.of(2026, 12, 19), m.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 21), m.end.toLocalDate())
    }

    @Test fun parsesThisWeekendOnSundayWithoutGoingPast() {
        val m = singleMention("Coffee this weekend?", refSun)
        assertEquals(LocalDate.of(2026, 12, 13), m.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 14), m.end.toLocalDate())
    }

    @Test fun parsesSaturdayMorning() {
        val m = singleMention("Coffee Saturday morning?")
        assertEquals(LocalDate.of(2026, 12, 12), m.start.toLocalDate())
        assertEquals(LocalTime.of(8, 0), m.start.toLocalTime())
        assertEquals(LocalTime.of(12, 0), m.end.toLocalTime())
        assertEquals(TimePrecision.PART_OF_DAY, m.precision)
    }

    @Test fun parsesShortWeekdayNames() {
        val m = singleMention("Meet Thu at 6pm")
        assertEquals(LocalDate.of(2026, 12, 10), m.start.toLocalDate())
        assertEquals(18, m.start.hour)
    }

    // ---- 3. Clock times & parts of day ----

    @Test fun parsesColonTimeDefaultsToEvening() {
        val m = singleMention("See you at 7:30")
        assertEquals(LocalTime.of(19, 30), m.start.toLocalTime())
        assertEquals(TimePrecision.MINUTE, m.precision)
    }

    @Test fun parsesCompact730TimeDefaultsToEvening() {
        val m = singleMention("Dinner at 730")
        assertEquals(LocalTime.of(19, 30), m.start.toLocalTime())
        assertEquals(TimePrecision.MINUTE, m.precision)
    }

    @Test fun parsesExplicit7pm() {
        val m = singleMention("Let's meet 7pm")
        assertEquals(LocalTime.of(19, 0), m.start.toLocalTime())
        assertEquals(TimePrecision.HOUR, m.precision)
    }

    @Test fun parsesExplicitMorningTime9am() {
        val m = singleMention("Coffee tomorrow 9am")
        assertEquals(LocalDate.of(2026, 12, 10), m.start.toLocalDate())
        assertEquals(LocalTime.of(9, 0), m.start.toLocalTime())
    }

    @Test fun parses24HourTime1900() {
        val m = singleMention("Reservation is at 19:00")
        assertEquals(LocalTime.of(19, 0), m.start.toLocalTime())
        assertEquals(TimePrecision.MINUTE, m.precision)
    }

    @Test fun parses8ishAsEveningHourWithLowerConfidence() {
        val m = singleMention("Drinks 8ish?")
        assertEquals(LocalTime.of(20, 0), m.start.toLocalTime())
        assertEquals(LocalTime.of(21, 0), m.end.toLocalTime())
        assertEquals(TimePrecision.HOUR, m.precision)
        assertTrue(m.confidence < 0.85)
    }

    @Test fun parsesNoonishAsNoonHour() {
        val m = singleMention("Lunch noonish tomorrow")
        assertEquals(LocalDate.of(2026, 12, 10), m.start.toLocalDate())
        assertEquals(LocalTime.of(12, 0), m.start.toLocalTime())
        assertEquals(TimePrecision.HOUR, m.precision)
    }

    @Test fun socialPlanAt8WithoutAmPmMeans2000() {
        val m = singleMention("Want to grab drinks Friday at 8?")
        assertEquals(LocalDate.of(2026, 12, 11), m.start.toLocalDate())
        assertEquals(LocalTime.of(20, 0), m.start.toLocalTime())
        assertEquals(TimePrecision.HOUR, m.precision)
    }

    @Test fun morningContextKeepsBareHourInMorning() {
        val m = singleMention("Coffee Saturday morning at 9")
        assertEquals(LocalDate.of(2026, 12, 12), m.start.toLocalDate())
        assertEquals(LocalTime.of(9, 0), m.start.toLocalTime())
    }

    @Test fun parsesAfterWorkWindow() {
        val m = singleMention("Drinks tomorrow after work?")
        assertEquals(LocalDate.of(2026, 12, 10), m.start.toLocalDate())
        assertEquals(LocalTime.of(17, 0), m.start.toLocalTime())
        assertEquals(LocalTime.of(20, 0), m.end.toLocalTime())
        assertEquals(TimePrecision.PART_OF_DAY, m.precision)
    }

    @Test fun parsesLunchWindow() {
        val m = singleMention("Meet for lunch Friday")
        assertEquals(LocalDate.of(2026, 12, 11), m.start.toLocalDate())
        assertEquals(LocalTime.of(11, 30), m.start.toLocalTime())
        assertEquals(LocalTime.of(14, 0), m.end.toLocalTime())
        assertEquals(TimePrecision.PART_OF_DAY, m.precision)
    }

    @Test fun parsesDinnerWindow() {
        val m = singleMention("Want to do dinner Friday?")
        assertEquals(LocalDate.of(2026, 12, 11), m.start.toLocalDate())
        assertEquals(LocalTime.of(18, 0), m.start.toLocalTime())
        assertEquals(LocalTime.of(21, 0), m.end.toLocalTime())
        assertEquals(TimePrecision.PART_OF_DAY, m.precision)
    }

    @Test fun pastClockTimeTodayRollsToTomorrow() {
        // Reference is 14:00; "10am" already passed today so rolls to tomorrow.
        val m = singleMention("Coffee at 10am?")
        assertEquals(LocalDate.of(2026, 12, 10), m.start.toLocalDate())
        assertEquals(LocalTime.of(10, 0), m.start.toLocalTime())
    }

    @Test fun mergesDateAndClockTimeIntoSingleSpan() {
        val text = "See you Dec 24 at 7:30pm!"
        val m = singleMention(text)
        assertEquals("Dec 24 at 7:30pm", text.substring(m.span.start, m.span.endExclusive))
        assertEquals(LocalDate.of(2026, 12, 24), m.start.toLocalDate())
        assertEquals(LocalTime.of(19, 30), m.start.toLocalTime())
    }

    // ---- 4. Relative times ----

    @Test fun parsesIn2Hours() {
        val m = singleMention("Free in 2 hours?")
        assertEquals(refWed.plusHours(2), m.start)
        assertEquals(TimePrecision.HOUR, m.precision)
    }

    @Test fun parsesInAnHour() {
        val m = singleMention("Meet in an hour")
        assertEquals(refWed.plusHours(1), m.start)
        assertEquals(TimePrecision.HOUR, m.precision)
    }

    @Test fun parsesIn30Minutes() {
        val m = singleMention("See you in 30 minutes")
        assertEquals(refWed.plusMinutes(30), m.start)
        assertEquals(TimePrecision.MINUTE, m.precision)
    }

    @Test fun parsesInHalfAnHour() {
        val m = singleMention("Meet in half an hour")
        assertEquals(refWed.plusMinutes(30), m.start)
        assertEquals(TimePrecision.MINUTE, m.precision)
    }

    @Test fun parsesInAFewDays() {
        val m = singleMention("Let's catch up in a few days")
        assertEquals(LocalDate.of(2026, 12, 12), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
        assertTrue(m.confidence < 0.75)
    }

    @Test fun parsesNextWeek() {
        val m = singleMention("Let's catch up next week")
        assertEquals(LocalDate.of(2026, 12, 14), m.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 21), m.end.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    @Test fun parsesIn2Weeks() {
        val m = singleMention("Coffee in 2 weeks?")
        assertEquals(LocalDate.of(2026, 12, 23), m.start.toLocalDate())
        assertEquals(TimePrecision.DAY, m.precision)
    }

    // ---- 5. DST safety (America/Chicago 2026) ----

    @Test fun dstSpringForwardElapsedHoursRemainExact() {
        // 2026 spring forward in America/Chicago: Sunday March 8, 2026 at 02:00 CST -> 03:00 CDT.
        val beforeGap = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, chicago)
        val m = singleMention("Meet in 2 hours", beforeGap)
        assertEquals(Duration.ofHours(2), Duration.between(beforeGap.toInstant(), m.start.toInstant()))
        assertEquals(LocalTime.of(4, 30), m.start.toLocalTime())
    }

    @Test fun dstSpringForwardMissingWallHourShiftsCleanly() {
        val satBeforeDst = ZonedDateTime.of(2026, 3, 7, 15, 0, 0, 0, chicago)
        val m = singleMention("Flight tomorrow at 2:30am", satBeforeDst)
        assertEquals(LocalDate.of(2026, 3, 8), m.start.toLocalDate())
        assertEquals(LocalTime.of(3, 30), m.start.toLocalTime())
    }

    @Test fun dstSpringForwardCalendarTomorrowKeepsWallTime() {
        val satBeforeDst = ZonedDateTime.of(2026, 3, 7, 15, 0, 0, 0, chicago)
        val m = singleMention("Coffee tomorrow at 10am", satBeforeDst)
        assertEquals(LocalDate.of(2026, 3, 8), m.start.toLocalDate())
        assertEquals(LocalTime.of(10, 0), m.start.toLocalTime())
    }

    @Test fun dstFallBackElapsedHoursRemainExact() {
        // 2026 fall back in America/Chicago: Sunday November 1, 2026 at 02:00 CDT -> 01:00 CST.
        val beforeFallback = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, chicago)
        val m = singleMention("Call in 2 hours", beforeFallback)
        assertEquals(Duration.ofHours(2), Duration.between(beforeFallback.toInstant(), m.start.toInstant()))
        assertEquals(LocalTime.of(1, 30), m.start.toLocalTime())
    }

    @Test fun dstFallBackCalendarTomorrowKeepsWallTime() {
        val satBeforeFall = ZonedDateTime.of(2026, 10, 31, 15, 0, 0, 0, chicago)
        val m = singleMention("Dinner tomorrow at 7pm", satBeforeFall)
        assertEquals(LocalDate.of(2026, 11, 1), m.start.toLocalDate())
        assertEquals(LocalTime.of(19, 0), m.start.toLocalTime())
    }

    // ---- 6. Plan detection & categories ----

    @Test fun detectsDrinksPlan() {
        val result = TimeParser.parse("want to grab drinks Friday?", refWed)
        val plan = result.plans.single()
        assertEquals(PlanCategory.DRINKS, plan.category)
        assertEquals(LocalDate.of(2026, 12, 11), plan.mention.start.toLocalDate())
    }

    @Test fun detectsCoffeePlan() {
        val result = TimeParser.parse("Wanna get coffee Saturday morning?", refWed)
        val plan = result.plans.single()
        assertEquals(PlanCategory.COFFEE, plan.category)
        assertEquals(LocalDate.of(2026, 12, 12), plan.mention.start.toLocalDate())
    }

    @Test fun detectsDinnerPlan() {
        val result = TimeParser.parse("Let's get sushi Thursday at 7:30", refWed)
        val plan = result.plans.single()
        assertEquals(PlanCategory.DINNER, plan.category)
        assertEquals(LocalTime.of(19, 30), plan.mention.start.toLocalTime())
    }

    @Test fun detectsMoviePlan() {
        val result = TimeParser.parse("Should we see a movie tonight?", refWed)
        val plan = result.plans.single()
        assertEquals(PlanCategory.MOVIE, plan.category)
    }

    @Test fun detectsWalkPlan() {
        val result = TimeParser.parse("Up for a walk in the park Sunday?", refWed)
        val plan = result.plans.single()
        assertEquals(PlanCategory.WALK, plan.category)
    }

    @Test fun detectsOtherMeetupPlan() {
        val result = TimeParser.parse("we should do this Saturday", refWed)
        val plan = result.plans.single()
        assertEquals(PlanCategory.OTHER, plan.category)
        assertEquals(LocalDate.of(2026, 12, 12), plan.mention.start.toLocalDate())
    }

    // ---- 7. Negation, vagueness & non-plans ----

    @Test fun rejectsNegatedCantDoFriday() {
        val result = TimeParser.parse("Sorry, I can't do Friday", refWed)
        assertEquals(1, result.mentions.size)
        assertTrue(result.plans.isEmpty())
    }

    @Test fun rejectsNegatedNotThisWeekend() {
        val result = TimeParser.parse("Not this weekend, maybe next month", refWed)
        assertTrue(result.plans.isEmpty())
    }

    @Test fun rejectsVagueMaybeSometime() {
        val result = TimeParser.parse("Let's grab coffee maybe sometime next week", refWed)
        assertTrue(result.plans.isEmpty())
    }

    @Test fun rejectsBusyOrWorkingClause() {
        val result = TimeParser.parse("I'm busy Saturday and working late Friday", refWed)
        assertTrue(result.plans.isEmpty())
    }

    @Test fun rejectsCancelledPlan() {
        val result = TimeParser.parse("Need to cancel dinner tonight, raincheck!", refWed)
        assertTrue(result.plans.isEmpty())
    }

    @Test fun contrastiveNegationAcceptsOnlyAlternativeDay() {
        val result = TimeParser.parse("I can't do Friday, how about drinks Saturday at 8?", refWed)
        assertEquals(2, result.mentions.size)
        val plan = result.plans.single()
        assertEquals(PlanCategory.DRINKS, plan.category)
        assertEquals(LocalDate.of(2026, 12, 12), plan.mention.start.toLocalDate())
        assertEquals(20, plan.mention.start.hour)
    }

    @Test fun nonMeetupTimeMentionProducesNoPlan() {
        val result = TimeParser.parse("My package arrives Friday at 3pm", refWed)
        assertEquals(1, result.mentions.size)
        assertTrue(result.plans.isEmpty())
    }

    @Test fun emptyAndPlainTextReturnEmptyResults() {
        assertTrue(TimeParser.parse("", refWed).mentions.isEmpty())
        assertTrue(TimeParser.parse("That sounded really fun!", refWed).mentions.isEmpty())
    }

    // ---- 8. Privacy & span guarantees ----

    @Test fun outputsStoreSpansOnlyAndNeverRevealTextInToString() {
        val secret = "Ottoline at Larch Bistro"
        val text = "Hey $secret, want to grab drinks Friday at 8?"
        val result = TimeParser.parse(text, refWed)
        val plan = result.plans.single()

        assertEquals("Friday at 8", text.substring(plan.mention.span.start, plan.mention.span.endExclusive))
        for (str in listOf(result.toString(), plan.toString(), plan.mention.toString(), plan.mention.span.toString())) {
            assertFalse("Leaked personal text in: $str", str.contains("Ottoline"))
            assertFalse("Leaked personal text in: $str", str.contains("Larch"))
            assertFalse("Leaked chat text in: $str", str.contains("Friday"))
        }
    }
}
