package app.parlance.core.common

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class FreeTimesTest {
    private val zone = ZoneId.of("America/Chicago")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone)
    private fun busy(from: String, until: String) = TimeSpan(at(from).toInstant(), at(until).toInstant())

    @Test
    fun eveningsAndWeekendsMinusWhatsBusy() {
        // Thursday the 24th at 6:45 PM, through Saturday.
        val free = freeTimes(
            listOf(
                busy("2026-12-25T00:00", "2026-12-26T00:00"),
                busy("2026-12-26T13:00", "2026-12-26T15:00"),
                busy("2026-12-26T14:00", "2026-12-26T14:30"),
                busy("2026-12-26T16:00", "2026-12-26T17:00"),
            ),
            at("2026-12-24T18:15"), days = 3,
        )
        val saturday = LocalDate.of(2026, 12, 26)
        assertEquals(
            listOf(
                FreeTime(LocalDate.of(2026, 12, 24), LocalTime.of(20, 15), LocalTime.of(22, 0)),
                FreeTime(saturday, LocalTime.of(11, 30), LocalTime.of(13, 0)),
                FreeTime(saturday, LocalTime.of(17, 0), LocalTime.of(22, 0)),
            ),
            free,
        )
    }
}
