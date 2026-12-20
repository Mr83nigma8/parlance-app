package app.parlance.core.occasions

import app.parlance.core.occasions.MilestoneStart.*
import app.parlance.core.occasions.OccasionKind.*
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. Relationship start dates are invented. Holiday expectations are fixed calendar dates. */
class OccasionsTest {
    private val all = OccasionKind.entries.toSet()
    private val milestones = setOf(ONE_MONTH, THREE_MONTHS, SIX_MONTHS, ANNIVERSARY)
    private val january = LocalDate.of(2026, 1, 1)
    private fun date(s: String) = LocalDate.parse(s)
    private fun calendar(start: String) = Occasions(mapOf(FIRST_DATE to date(start)))
    private fun check(kind: OccasionKind, expected: String) {
        val d = date(expected)
        assertEquals(d, Occasions.holidays(d.year).single { it.kind == kind }.date)
    }

    private fun checkYears(kind: OccasionKind, vararg dates: String) = dates.forEach { check(kind, it) }
    private fun first(start: String, kind: OccasionKind) =
        calendar(start).upcoming(date(start), 370, setOf(kind)).single().date

    @Test fun easter2026() = check(EASTER,"2026-04-05")
    @Test fun easter2027() = check(EASTER,"2027-03-28")
    @Test fun easter2028() = check(EASTER,"2028-04-16")
    @Test fun easter2029() = check(EASTER,"2029-04-01")
    @Test fun easter2030() = check(EASTER,"2030-04-21")
    @Test fun easter2031() = check(EASTER,"2031-04-13")
    @Test fun easter2032() = check(EASTER,"2032-03-28")
    @Test fun easter2033() = check(EASTER,"2033-04-17")
    @Test fun easter2034() = check(EASTER,"2034-04-09")
    @Test fun easter2035() = check(EASTER,"2035-03-25")
    @Test fun earliestEaster() = check(EASTER,"1818-03-22")
    @Test fun latestEaster() = check(EASTER,"1943-04-25")
    @Test fun centuryException() = check(EASTER,"2100-03-28")
    @Test fun alwaysSunday() {
        for (year in 1800..2400) {
            assertEquals(DayOfWeek.SUNDAY, Occasions.holidays(year).single { it.kind == EASTER }.date.dayOfWeek)
        }
    }
    @Test fun kingDay() = checkYears(MARTIN_LUTHER_KING_JR_DAY,"2026-01-19","2027-01-18","2028-01-17","2035-01-15")
    @Test fun mothersDay() = checkYears(MOTHERS_DAY,"2026-05-10","2027-05-09","2028-05-14","2035-05-13")
    @Test fun memorialDay() = checkYears(MEMORIAL_DAY,"2026-05-25","2027-05-31","2028-05-29","2035-05-28")
    @Test fun fathersDay() = checkYears(FATHERS_DAY,"2026-06-21","2027-06-20","2028-06-18","2035-06-17")
    @Test fun laborDay() = checkYears(LABOR_DAY,"2026-09-07","2027-09-06","2028-09-04","2035-09-03")
    @Test fun thanksgiving() = checkYears(THANKSGIVING,"2026-11-26","2027-11-25","2028-11-23","2035-11-22")
    @Test fun newYear() = check(NEW_YEARS_DAY,"2026-01-01")
    @Test fun valentine() = check(VALENTINES_DAY,"2028-02-14")
    @Test fun independence() = check(INDEPENDENCE_DAY,"2026-07-04")
    @Test fun halloween() = check(HALLOWEEN,"2026-10-31")
    @Test fun christmasEve() = check(CHRISTMAS_EVE,"2026-12-24")
    @Test fun christmas() = check(CHRISTMAS_DAY,"2026-12-25")
    @Test fun newYearsEve() = check(NEW_YEARS_EVE,"2026-12-31")
    @Test fun holidaysPerYear() = assertEquals(14, Occasions().upcoming(january,365,all).size)
    @Test fun valentinesPlanningLead() = assertEquals(14,Occasions.holidays(2026).single { it.kind == VALENTINES_DAY }.leadDays)
    @Test fun validLeadForAll() = assertTrue(all.all { it.leadDays > 0 })
    @Test fun endOfJanuary() = assertEquals(date("2026-02-28"),first("2026-01-31",ONE_MONTH))
    @Test fun endOfJanuaryLeap() = assertEquals(date("2028-02-29"),first("2028-01-31",ONE_MONTH))
    @Test fun threeMonthsUsesOriginalDay() = assertEquals(date("2026-04-30"),first("2026-01-31",THREE_MONTHS))
    @Test fun sixMonthsUsesOriginalDay() = assertEquals(date("2026-07-31"),first("2026-01-31",SIX_MONTHS))
    @Test fun leapAnniversary() = assertEquals(date("2029-02-28"),first("2028-02-29",ANNIVERSARY))
    @Test fun leapDayReturns() {
        val result = calendar("2028-02-29").upcoming(date("2032-01-01"),366,setOf(ANNIVERSARY))
        assertEquals(date("2032-02-29"),result.single().date)
    }
    @Test fun noMilestoneAtStart() = assertTrue(calendar("2026-01-01").upcoming(january,1,milestones).isEmpty())
    @Test fun monthsDoNotRecurEachYear() = assertEquals(1,calendar("2026-01-01").upcoming(january,2000,setOf(ONE_MONTH)).size)
    @Test fun eachYearAfterFirst() = assertEquals(4,calendar("2026-01-01").upcoming(january,1500,setOf(ANNIVERSARY)).size)
    @Test fun crossYearMilestone() = assertEquals(date("2027-01-29"),first("2026-12-29",ONE_MONTH))
    @Test fun noStarts() = assertTrue(Occasions().upcoming(january,1000,milestones).isEmpty())
    @Test fun futureStarts() = assertTrue(calendar("2027-01-01").upcoming(january,365,milestones).isEmpty())
    @Test fun tiesKeepAllThreeOriginsInStableOrder() {
        val c = Occasions(mapOf(TOGETHER_SINCE to january, FIRST_DATE to january, FIRST_MESSAGE to january))
        assertEquals(listOf(FIRST_MESSAGE,FIRST_DATE,TOGETHER_SINCE),c.upcoming(january,40,milestones).map { it.start })
    }
    @Test fun sameDayAsHoliday() {
        val result = calendar("2026-01-14").upcoming(date("2026-02-14"),1,all)
        assertEquals(listOf(VALENTINES_DAY,ONE_MONTH),result.map { it.kind })
    }
    @Test fun newYearBoundary() {
        val result = Occasions().upcoming(date("2026-12-31"),2,all)
        assertEquals(listOf(NEW_YEARS_EVE,NEW_YEARS_DAY),result.map { it.kind })
    }
    @Test fun endIsExclusive() = assertTrue(Occasions().upcoming(date("2026-02-13"),1,all).isEmpty())
    @Test fun todayIsIncluded() = assertEquals(NEW_YEARS_DAY, Occasions().upcoming(january,1,all).single().kind)
    @Test fun emptyFilter() = assertTrue(Occasions().upcoming(january,12,emptySet()).isEmpty())
    @Test fun zeroDays() = assertTrue(Occasions().upcoming(january,0,all).isEmpty())
    @Test fun negativeDays() { assertThrows(IllegalArgumentException::class.java) { Occasions().upcoming(january,-1,all) } }
    @Test fun upperBoundary() = assertEquals(NEW_YEARS_EVE,Occasions().upcoming(LocalDate.MAX,3,all).single().kind)
    @Test fun sortedAcrossMultipleYears() {
        val dates = calendar("2026-01-31").upcoming(january,1000,all).map { it.date }
        assertEquals(dates.sorted(),dates)
    }
}
