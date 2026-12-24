package app.parlance.feature.safedate

import app.parlance.core.checkin.CheckInEngine
import app.parlance.core.checkin.CheckInStatus
import app.parlance.core.checkin.Place
import app.parlance.core.checkin.SafetyPlan
import app.parlance.core.checkin.State
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.UUID
import kotlinx.serialization.Serializable

internal val dateFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

internal data class Draft(
    val start: String = defaultStart(),
    val end: String = defaultEnd(),
    val place: Place = Place.UNKNOWN,
    val first: Boolean = true,
    val minutes: Int = 30,
    val name: String = "",
    val number: String = "",
) {
    override fun toString() = "Draft()"

    fun build(now: Instant, zone: ZoneId = ZoneId.systemDefault()): Session {
        fun parse(text: String): Instant {
            val local = LocalDateTime.parse(text.trim(), dateFormat)
            return local.atOffset(zone.rules.getValidOffsets(local).single()).toInstant()
        }
        val from = parse(start)
        val to = parse(end)
        require(from < to && to > now && Duration.between(from, to) <= Duration.ofDays(1))
        val phone = number.filterNot { it in " ()-" }
        require((phone.isEmpty() && name.isBlank()) || phone.matches(Regex("[+]?[0-9]{3,15}")))
        return Session(from.toEpochMilli(), to.toEpochMilli(), minutes, place.name, first, name.trim(), phone)
    }

    fun suggestsPublic() = SafetyPlan(Instant.EPOCH, Instant.EPOCH.plusSeconds(1), place, emptyList(), firstDate = first).advice != null

    companion object {
        /** Builds a default draft whose start and end are always unique local wall times, even on DST nights. */
        fun default(now: ZonedDateTime = ZonedDateTime.now()): Draft {
            val startTime = uniqueLocalAfter(now)
            val endTime = uniqueLocalAfter(startTime.plusHours(2))
            return Draft(
                start = dateFormat.format(startTime.toLocalDateTime()),
                end = dateFormat.format(endTime.toLocalDateTime()),
            )
        }

        private fun defaultStart(now: ZonedDateTime = ZonedDateTime.now()): String =
            dateFormat.format(uniqueLocalAfter(now).toLocalDateTime())

        private fun defaultEnd(now: ZonedDateTime = ZonedDateTime.now()): String =
            dateFormat.format(uniqueLocalAfter(uniqueLocalAfter(now).plusHours(2)).toLocalDateTime())

        private fun uniqueLocalAfter(zoned: ZonedDateTime): ZonedDateTime {
            var candidate = zoned.withSecond(0).withNano(0)
            val rules = candidate.zone.rules
            // On a fall-back overlap hour, shift forward past the overlap so wall-clock parsing stays unambiguous.
            while (rules.getValidOffsets(candidate.toLocalDateTime()).size != 1) {
                candidate = candidate.plusHours(1)
            }
            return candidate
        }
    }
}

@Serializable
internal data class Schedule(val active: Session? = null) {
    override fun toString() = "Schedule()"
}

internal enum class Action { OK, SNOOZE, EXTEND, END }

@Serializable
internal data class Answer(val at: Long, val snoozed: Boolean) {
    override fun toString() = "Answer()"
}

/** Persist only the inputs needed to replay answered and deferred check-ins after a restart. */
@Serializable
internal data class Session(
    val start: Long,
    val end: Long,
    val minutes: Int,
    val place: String,
    val first: Boolean,
    val name: String,
    val phone: String,
    val times: List<Long> = emptyList(),
    val answers: List<Answer> = emptyList(),
    val token: String = UUID.randomUUID().toString(),
) {
    override fun toString() = "Session()"

    private val timeline get() = times.ifEmpty { reminders(start, end, minutes) }

    private fun engine(now: Instant): CheckInEngine {
        val clock = ReplayClock(now)
        val engine = CheckInEngine(
            SafetyPlan(
                Instant.ofEpochMilli(start), Instant.ofEpochMilli(end), Place.valueOf(place),
                timeline.map(Instant::ofEpochMilli), if (phone.isBlank()) null else "trusted", first,
            ),
            clock,
        )
        for (answer in answers) {
            clock.time = Instant.ofEpochMilli(answer.at)
            check(if (answer.snoozed) engine.snooze() else engine.checkIn())
        }
        clock.time = now
        return engine
    }

    fun status(now: Instant): CheckInStatus = engine(now).status()
    fun canSnooze(now: Instant) = engine(now).snooze()

    fun act(action: Action, now: Instant): Session? {
        val current = engine(now)
        val next = UUID.randomUUID().toString()
        return when (action) {
            Action.END -> null
            Action.EXTEND -> {
                val until = maxOf(Instant.ofEpochMilli(end), now).plusSeconds(1800)
                if (!current.extend(until)) return this
                val more = reminders(maxOf(end, now.toEpochMilli()), until.toEpochMilli(), minutes)
                copy(end = until.toEpochMilli(), times = timeline + more, token = next)
            }
            Action.OK, Action.SNOOZE -> {
                val snooze = action == Action.SNOOZE
                if (!(if (snooze) current.snooze() else current.checkIn())) return this
                if (current.status().state == State.ENDED) return null
                copy(answers = answers + Answer(now.toEpochMilli(), snooze), token = next)
            }
        }
    }
}

private class ReplayClock(var time: Instant) : Clock() {
    override fun instant() = time
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = Clock.fixed(time, zone)
}

private fun reminders(start: Long, end: Long, minutes: Int): List<Long> {
    require(minutes in 1..1440 && end > start && end - start in 1L..86_400_000L)
    return buildList {
        var at = start
        while (at < end) {
            at = minOf(at + minutes * 60_000L, end)
            add(at)
        }
    }
}
