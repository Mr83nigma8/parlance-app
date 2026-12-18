package app.parlance.core.gateway

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST FAKE: keeps the cap's record in memory, as the phone keeps it in a small preferences file. */
class InMemoryCapStorage(var record: CapRecord? = null) : CapStorage {
    override fun read(): CapRecord? = record

    override fun write(record: CapRecord) {
        this.record = record
    }
}

class DailyRequestCapTest {

    private val storage = InMemoryCapStorage()
    private var now: Instant = Instant.parse("2026-12-17T20:00:00Z")
    private var zone: ZoneId = ZoneId.of("America/New_York")

    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)

        override fun instant(): Instant = now
    }

    private val cap = DailyRequestCap(storage, clock) { zone }

    @Test
    fun startsAt50ADayWithNothingUsed() {
        assertEquals(CapStatus(used = 0, limit = 50), cap.status())
        assertNull("Reading alone stores nothing", storage.record)
    }

    @Test
    fun countsEachRequestUntilTheLimitThenRefuses() {
        cap.setLimit(3)

        assertTrue(cap.tryUse())
        assertTrue(cap.tryUse())
        assertTrue(cap.tryUse())
        assertFalse(cap.tryUse())
        assertFalse(cap.tryUse())
        assertEquals(CapStatus(used = 3, limit = 3), cap.status())
    }

    @Test
    fun theCountRestartsAtLocalMidnight() {
        cap.setLimit(1)
        assertTrue(cap.tryUse())
        assertFalse(cap.tryUse())

        // 11:59 pm in New York is still the same day there.
        now = Instant.parse("2026-12-18T04:59:00Z")
        assertFalse(cap.tryUse())

        now = Instant.parse("2026-12-18T05:00:00Z")
        assertEquals(CapStatus(used = 0, limit = 1), cap.status())
        assertTrue(cap.tryUse())
    }

    @Test
    fun raisingTheLimitKeepsTodaysCount() {
        cap.setLimit(2)
        cap.tryUse()
        cap.tryUse()
        assertFalse(cap.tryUse())

        cap.setLimit(5)

        assertEquals(CapStatus(used = 2, limit = 5), cap.status())
        assertTrue(cap.tryUse())
    }

    @Test
    fun theLimitStaysWithinItsRange() {
        for (limit in listOf(0, -1, 1001)) {
            assertTrue("$limit", runCatching { cap.setLimit(limit) }.exceptionOrNull() is IllegalArgumentException)
        }
        cap.setLimit(1)
        cap.setLimit(1000)
        assertEquals(1000, cap.status().limit)
    }

    @Test
    fun aDamagedRecordFallsBackToSafeValues() {
        val today = java.time.LocalDate.now(clock.withZone(zone)).toEpochDay()
        storage.record = CapRecord(epochDay = today, used = -4, limit = 0)

        assertEquals(CapStatus(used = 0, limit = DailyRequestCap.DEFAULT_LIMIT), cap.status())
    }

    @Test
    fun onlyTheDayAndTwoNumbersAreStored() {
        cap.tryUse()

        val stored = storage.record!!
        assertEquals(CapRecord(stored.epochDay, used = 1, limit = 50), stored)
    }
}
