package app.parlance.core.gateway

import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** Everything the cap stores: a day and two numbers. Never anything about a conversation. */
data class CapRecord(val epochDay: Long, val used: Int, val limit: Int)

/** Where the cap keeps its [CapRecord]: on the phone, quick to read and write. */
interface CapStorage {
    fun read(): CapRecord?

    fun write(record: CapRecord)
}

/** Today's use of the daily limit. */
data class CapStatus(val used: Int, val limit: Int)

/**
 * The phone's own daily limit on requests to Gemini, a guard against unexpected costs (DECISIONS,
 * 2026-12-17). Every request counts once when it's sent, whatever the answer, including key tests.
 * Only the count is stored. The day starts at midnight in the phone's time zone.
 */
class DailyRequestCap(
    private val storage: CapStorage,
    private val clock: Clock = Clock.systemUTC(),
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {

    @Synchronized
    fun status(): CapStatus {
        val record = current()
        return CapStatus(record.used, record.limit)
    }

    /** Counts one request if today's limit allows it. False means the limit is used up: send nothing. */
    @Synchronized
    fun tryUse(): Boolean {
        val record = current()
        if (record.used >= record.limit) return false
        storage.write(record.copy(used = record.used + 1))
        return true
    }

    /** Changes the daily limit, from [MIN_LIMIT] to [MAX_LIMIT]. Today's count stays. */
    @Synchronized
    fun setLimit(limit: Int) {
        require(limit in MIN_LIMIT..MAX_LIMIT) { "The daily limit is $MIN_LIMIT to $MAX_LIMIT requests." }
        storage.write(current().copy(limit = limit))
    }

    /** The stored record for today, or a fresh one when the stored one is from another day. */
    private fun current(): CapRecord {
        val today = LocalDate.now(clock.withZone(zone())).toEpochDay()
        val stored = storage.read()
        val limit = stored?.limit?.takeIf { it in MIN_LIMIT..MAX_LIMIT } ?: DEFAULT_LIMIT
        return if (stored == null || stored.epochDay != today) {
            CapRecord(today, used = 0, limit = limit)
        } else {
            CapRecord(today, used = stored.used.coerceAtLeast(0), limit = limit)
        }
    }

    companion object {
        const val DEFAULT_LIMIT = 50
        const val MIN_LIMIT = 1
        const val MAX_LIMIT = 1000
    }
}
