package app.parlance.core.common

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** A stretch of time, with nothing about what's in it. */
class TimeSpan(val start: Instant, val end: Instant) {
    override fun toString(): String = "TimeSpan"
}

/** When he has nothing on, [from] until [until] on [day]. */
data class FreeTime(val day: LocalDate, val from: LocalTime, val until: LocalTime)

/**
 * The times he could see someone in the next week: evenings, and from late morning at the weekend, minus
 * what's busy. Only stretches of at least [atLeast] count, and nothing in the next two hours.
 */
fun freeTimes(busy: List<TimeSpan>, now: ZonedDateTime, days: Int = 7, atLeast: Duration = Duration.ofMinutes(90)): List<FreeTime> = buildList {
    val earliest = now.plusHours(2).toInstant()
    val taken = busy.filter { it.end > it.start }.sortedBy { it.start }
    for (offset in 0 until days) {
        val day = now.toLocalDate().plusDays(offset.toLong())
        val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
        val close = day.atTime(22, 0).atZone(now.zone).toInstant()
        var start = maxOf(day.atTime(if (weekend) 11 else 17, 30).atZone(now.zone).toInstant(), earliest)
        fun offer(end: Instant) {
            if (Duration.between(start, end) < atLeast) return
            add(FreeTime(day, start.atZone(now.zone).toLocalTime().withSecond(0).withNano(0), end.atZone(now.zone).toLocalTime()))
        }
        for (span in taken) {
            if (span.start >= close) break
            if (span.end <= start) continue
            offer(span.start)
            start = span.end
        }
        offer(close)
    }
}
