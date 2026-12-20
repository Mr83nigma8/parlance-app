package app.parlance.core.occasions

import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.LocalDate
import java.time.Month.*
import java.time.Year
import java.time.temporal.TemporalAdjusters.dayOfWeekInMonth
import java.time.temporal.TemporalAdjusters.lastInMonth

/** Suggested calendar days of preparation. The caller decides whether to set a reminder. */
enum class OccasionKind(val leadDays: Int) {
    NEW_YEARS_DAY(7), MARTIN_LUTHER_KING_JR_DAY(7), VALENTINES_DAY(14), EASTER(7),
    MOTHERS_DAY(14), MEMORIAL_DAY(7), FATHERS_DAY(14), INDEPENDENCE_DAY(7), LABOR_DAY(7),
    HALLOWEEN(14), THANKSGIVING(14), CHRISTMAS_EVE(21), CHRISTMAS_DAY(21), NEW_YEARS_EVE(14),
    ONE_MONTH(3), THREE_MONTHS(5), SIX_MONTHS(7), ANNIVERSARY(14),
}

enum class MilestoneStart { FIRST_MESSAGE, FIRST_DATE, TOGETHER_SINCE }

data class Occasion(
    val kind: OccasionKind,
    val date: LocalDate,
    val start: MilestoneStart? = null,
) {
    val leadDays: Int get() = kind.leadDays
}

/** One calendar per relationship. No identities, display text or platform services. */
class Occasions(starts: Map<MilestoneStart, LocalDate> = emptyMap()) {
    private val starts = starts.toMap()

    /** The first of [days] calendar dates is [from]. Days are counted independently of time zones. */
    fun upcoming(from: LocalDate, days: Int, enabled: Set<OccasionKind>): List<Occasion> {
        require(days >= 0)
        if (days == 0 || enabled.isEmpty()) return emptyList()
        val last = LocalDate.ofEpochDay(minOf(from.toEpochDay() + days - 1, LocalDate.MAX.toEpochDay()))
        val results = mutableListOf<Occasion>()
        fun include(kind: OccasionKind, date: LocalDate, start: MilestoneStart? = null) {
            if (kind in enabled && date in from..last) results += Occasion(kind, date, start)
        }

        if (enabled.any { it !in milestoneKinds }) {
            for (year in from.year..last.year) {
                for (holiday in holidays(year)) include(holiday.kind, holiday.date)
            }
        }
        for ((start, date) in starts) {
            if (date >= last) continue
            // Compute every offset from the original date, never from a shortened February.
            for ((months, kind) in monthOffsets) {
                if (kind in enabled && date <= LocalDate.MAX.minusMonths(months)) {
                    include(kind, date.plusMonths(months), start)
                }
            }
            if (OccasionKind.ANNIVERSARY in enabled) {
                for (year in maxOf(date.year + 1, from.year)..last.year) {
                    include(OccasionKind.ANNIVERSARY, date.withYear(year), start)
                }
            }
        }
        return results.sortedWith(compareBy({ it.date }, { it.kind }, { it.start }))
    }

    companion object {
        private val monthOffsets = mapOf(
            1L to OccasionKind.ONE_MONTH,
            3L to OccasionKind.THREE_MONTHS,
            6L to OccasionKind.SIX_MONTHS,
        )
        private val milestoneKinds = monthOffsets.values.toSet() + OccasionKind.ANNIVERSARY

        /** Actual calendar dates under the requested US rules, independent of observed days off. */
        fun holidays(year: Int): List<Occasion> {
            val y = Year.of(year)
            return listOf(
                Occasion(OccasionKind.NEW_YEARS_DAY, y.atDay(1)),
                Occasion(OccasionKind.MARTIN_LUTHER_KING_JR_DAY, y.atDay(1).with(dayOfWeekInMonth(3, MONDAY))),
                Occasion(OccasionKind.VALENTINES_DAY, LocalDate.of(year, FEBRUARY, 14)),
                Occasion(OccasionKind.EASTER, easter(year)),
                Occasion(OccasionKind.MOTHERS_DAY, y.atMonth(MAY).atDay(1).with(dayOfWeekInMonth(2, SUNDAY))),
                Occasion(OccasionKind.MEMORIAL_DAY, y.atMonth(MAY).atDay(1).with(lastInMonth(MONDAY))),
                Occasion(OccasionKind.FATHERS_DAY, y.atMonth(JUNE).atDay(1).with(dayOfWeekInMonth(3, SUNDAY))),
                Occasion(OccasionKind.INDEPENDENCE_DAY, LocalDate.of(year, JULY, 4)),
                Occasion(OccasionKind.LABOR_DAY, y.atMonth(SEPTEMBER).atDay(1).with(dayOfWeekInMonth(1, MONDAY))),
                Occasion(OccasionKind.HALLOWEEN, LocalDate.of(year, OCTOBER, 31)),
                Occasion(OccasionKind.THANKSGIVING, y.atMonth(NOVEMBER).atDay(1).with(dayOfWeekInMonth(4, THURSDAY))),
                Occasion(OccasionKind.CHRISTMAS_EVE, LocalDate.of(year, DECEMBER, 24)),
                Occasion(OccasionKind.CHRISTMAS_DAY, LocalDate.of(year, DECEMBER, 25)),
                Occasion(OccasionKind.NEW_YEARS_EVE, LocalDate.of(year, DECEMBER, 31)),
            )
        }

        /** Gregorian computus (Meeus/Jones/Butcher), extended with floor division for ISO years. */
        private fun easter(year: Int): LocalDate {
            val a = year.mod(19)
            val b = year.floorDiv(100)
            val c = year.mod(100)
            val d = b.floorDiv(4)
            val e = b.mod(4)
            val f = (b + 8).floorDiv(25)
            val g = (b - f + 1).floorDiv(3)
            val h = (19 * a + b - d - g + 15).mod(30)
            val i = c / 4
            val k = c % 4
            val l = (32 + 2 * e + 2 * i - h - k).mod(7)
            val m = (a + 11 * h + 22 * l) / 451
            val value = h + l - 7 * m + 114
            return LocalDate.of(year, value / 31, value % 31 + 1)
        }
    }
}
