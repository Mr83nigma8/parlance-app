package app.parlance.feature.reply

import org.junit.Assert.assertEquals
import org.junit.Test

class RetryWaitTest {

    @Test
    fun noPositiveWaitIsUnknown() {
        assertEquals(RetryWait.Unknown, RetryWait.fromSeconds(null))
        assertEquals(RetryWait.Unknown, RetryWait.fromSeconds(0))
        assertEquals(RetryWait.Unknown, RetryWait.fromSeconds(-5))
    }

    @Test
    fun underAnHourRoundsUpToWholeMinutes() {
        assertEquals(RetryWait.Minutes(1), RetryWait.fromSeconds(1))
        assertEquals(RetryWait.Minutes(2), RetryWait.fromSeconds(90))
        assertEquals(RetryWait.Minutes(60), RetryWait.fromSeconds(3_599))
    }

    @Test
    fun anHourOrMoreRoundsToTheNearestHour() {
        assertEquals(RetryWait.Hours(1), RetryWait.fromSeconds(3_600))
        assertEquals(RetryWait.Hours(1), RetryWait.fromSeconds(5_399))
        assertEquals(RetryWait.Hours(2), RetryWait.fromSeconds(5_400))
        assertEquals(RetryWait.Hours(24), RetryWait.fromSeconds(86_400))
    }

    @Test
    fun absurdWaitsAreCappedAtAWeek() {
        assertEquals(RetryWait.Hours(168), RetryWait.fromSeconds(Long.MAX_VALUE))
    }
}
