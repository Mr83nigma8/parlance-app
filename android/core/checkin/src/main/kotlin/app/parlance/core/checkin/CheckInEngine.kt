package app.parlance.core.checkin

import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * In-memory rules for one plan. Commands return false when unavailable and read the clock once.
 * No delivery, contact lookup, location data or background monitoring. Each proposal requires
 * fresh owner confirmation outside this module, even if a trusted contact is already on the plan.
 */
class CheckInEngine(
    val plan: SafetyPlan,
    private val clock: Clock,
    private val maxSharing: Duration = Duration.ofHours(3),
) {
    private val times = plan.checkIns
    private var end = plan.expectedEnd
    private var terminal: State? = null
    private var index = 0
    private var snoozes = 0
    private var deferred: Instant? = null
    private var sharingUntil: Instant? = null
    private var lastRead: Instant? = null

    init {
        require(maxSharing > Duration.ZERO && maxSharing <= Duration.ofHours(12))
    }

    private val due: Instant? get() = deferred ?: times.getOrNull(index)
    private val pending: Boolean get() = terminal == null

    private fun now(): Instant {
        val at = clock.instant()
        // A clock rollback must not prolong consent. Expired sessions never restart on their own.
        if (lastRead?.let { at < it } == true || sharingUntil?.let { at >= it } == true) {
            sharingUntil = null
        }
        lastRead = at
        // A reminder at the expected end still needs an answer, even after the grace period.
        if (pending && at >= end && due == null) terminal = State.ENDED
        return at
    }

    private fun state(at: Instant): State {
        terminal?.let { return it }
        if (at < plan.start) return State.SCHEDULED
        val next = due
        if (next == null || at < next) return State.ACTIVE
        return if (at < next.plus(plan.grace)) State.CHECK_IN_DUE else State.OVERDUE
    }

    @Synchronized
    fun status(): CheckInStatus {
        val at = now()
        val state = state(at)
        val next = due.takeIf { pending }
        val transition = when (state) {
            State.SCHEDULED -> plan.start
            State.ACTIVE -> next ?: end
            State.CHECK_IN_DUE -> checkNotNull(next).plus(plan.grace)
            State.OVERDUE, State.CANCELLED, State.ENDED -> null
        }
        val wake = listOfNotNull(transition, sharingUntil).minOrNull()
        return CheckInStatus(state, end, next, if (pending) MAX_SNOOZES - snoozes else 0, sharingUntil, wake)
    }

    /** One explicit answer covers all reminders already due, never a future check-in. */
    @Synchronized
    fun checkIn(): Boolean {
        val at = now()
        if (!pending || due?.let { at >= it } != true) return false
        while (index < times.size && times[index] <= at) index++
        deferred = null
        snoozes = 0
        if (at >= end) terminal = State.ENDED
        return true
    }

    /** A deferral cannot hide the next reminder or carry the date past its expected end. */
    @Synchronized
    fun snooze(): Boolean {
        val at = now()
        if (!pending || due?.let { at >= it } != true || snoozes >= MAX_SNOOZES) return false
        if (Duration.between(at, end) < SNOOZE) return false
        val until = at.plus(SNOOZE)
        if (times.getOrNull(index + 1)?.let { until >= it } == true) return false
        deferred = until
        snoozes++
        return true
    }

    /** Extending the plan never extends a sharing session or acknowledges a pending reminder. */
    @Synchronized
    fun extend(newEnd: Instant): Boolean {
        val at = now()
        if (!pending || newEnd <= end || newEnd <= at) return false
        if (plan.grace > Duration.between(newEnd, Instant.MAX)) return false
        end = newEnd
        return true
    }

    @Synchronized
    fun endEarly(): Boolean {
        val at = now()
        if (!pending || at < plan.start) return false
        return finish(State.ENDED)
    }

    @Synchronized
    fun cancel(): Boolean {
        now()
        if (!pending) return false
        return finish(State.CANCELLED)
    }

    private fun finish(state: State): Boolean {
        terminal = state
        sharingUntil = null
        return true
    }

    /** Explicit owner opt-in. Reject silent renewal and cap permission at the current plan end. */
    @Synchronized
    fun startSharing(duration: Duration = maxSharing): Boolean {
        val at = now()
        if (!pending || at < plan.start || at >= end || sharingUntil != null) return false
        if (duration <= Duration.ZERO || duration > maxSharing) return false
        sharingUntil = at.plus(minOf(duration, Duration.between(at, end)))
        return true
    }

    @Synchronized
    fun stopSharing(): Boolean {
        now()
        if (sharingUntil == null) return false
        sharingUntil = null
        return true
    }

    private companion object {
        const val MAX_SNOOZES = 2
        val SNOOZE: Duration = Duration.ofMinutes(10)
    }
}
