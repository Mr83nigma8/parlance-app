package app.parlance.core.checkin

import java.time.Duration
import java.time.Instant

enum class Place { PUBLIC, PRIVATE, UNKNOWN }

enum class Advice { SUGGEST_PUBLIC_PLACE }

enum class State { SCHEDULED, ACTIVE, CHECK_IN_DUE, OVERDUE, ENDED, CANCELLED }

/** A prompt for the owner only. No action grants permission to contact anyone. */
enum class Proposal { ASK_OWNER_TO_CONTACT_TRUSTED_PERSON }

/** All times are instants. Resolve local date, time zone and any DST ambiguity at the UI boundary. */
class SafetyPlan(
    val start: Instant,
    val expectedEnd: Instant,
    val place: Place,
    checkIns: Collection<Instant>,
    val trustedContactId: String? = null,
    val firstDate: Boolean = false,
    val grace: Duration = Duration.ofMinutes(15),
) {
    private val times = checkIns.distinct().sorted()
    val checkIns: List<Instant> get() = times.toList()

    init {
        require(expectedEnd > start)
        require(times.all { it in start..expectedEnd })
        require(trustedContactId == null || trustedContactId.isNotBlank())
        require(!grace.isNegative && grace <= Duration.between(expectedEnd, Instant.MAX))
    }

    val advice: Advice? = if (firstDate && place != Place.PUBLIC) Advice.SUGGEST_PUBLIC_PLACE else null

    override fun toString() = "SafetyPlan(redacted)"
}

/** A point-in-time answer. Query again on wake and before using any sharing permission. */
class CheckInStatus internal constructor(
    val state: State,
    val expectedEnd: Instant,
    val nextCheckIn: Instant?,
    val snoozesRemaining: Int,
    val sharingUntil: Instant?,
    val nextWake: Instant?,
) {
    val sharingActive: Boolean get() = sharingUntil != null
    val proposal: Proposal? = if (state == State.OVERDUE) Proposal.ASK_OWNER_TO_CONTACT_TRUSTED_PERSON else null

    override fun toString() = "CheckInStatus($state)"
}
