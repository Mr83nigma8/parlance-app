package app.parlance.feature.keepintouch

import app.parlance.core.followups.*
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.Sender
import app.parlance.core.vault.ConnectionNotFoundException
import app.parlance.core.vault.ConnectionVault
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.serialization.Serializable

/** @property number tells two people of the same name apart; null for everyone else. */
internal class Person(val id: ConnectionId, val name: String, val handle: String?, val number: Int? = null) {
    override fun toString() = "Person()"
}

internal suspend fun ConnectionVault.person(id: ConnectionId): Person? = try {
    withConnection(id) { scope ->
        check(scope.connectionId == id)
        val person = scope.connection()
        check(person.id == id)
        val links = scope.links.all()
        check(links.all { it.connectionId == id })
        val link = links.firstOrNull { it.channel != Channel.SMS } ?: links.firstOrNull()
        Person(id, person.displayName, link?.handle)
    }
} catch (_: ConnectionNotFoundException) {
    null
}

internal suspend fun ConnectionVault.people(): List<Person> {
    val everyone = connections().mapNotNull { person(it.id) }
    return everyone.mapIndexed { index, one ->
        if (everyone.count { it.name.equals(one.name, ignoreCase = true) } < 2) one else Person(one.id, one.name, one.handle, index + 1)
    }
}

@Serializable
internal data class Turn(
    val at: Long,
    val unanswered: Int,
    val snoozeUntil: Long? = null,
    val done: Boolean = false,
) {
    init { require(unanswered in 0..3) }
    override fun toString() = "Turn()"

    /** Only sender order and the most recent time are known. Do not invent older timestamps. */
    fun thread(id: String): ConversationThread {
        val turns = List(maxOf(1, unanswered)) { index ->
            val sender = if (unanswered == 0) Sender.THEM else Sender.ME
            ChatMessage(sender, "", if (index == maxOf(1, unanswered) - 1) Instant.ofEpochMilli(at) else null)
        }
        return ConversationThread(id, turns, snoozeUntil?.let(Instant::ofEpochMilli))
    }
}

internal enum class Choice { ME, THEM, SNOOZE, DONE, RESUME, REMOVE }

@Serializable
internal data class Tracker(
    val turns: Map<String, Turn> = emptyMap(),
    val day: String = "",
    val shown: Set<String> = emptySet(),
    val used: Int = 0,
) {
    override fun toString() = "Tracker()"

    fun change(id: String, choice: Choice, now: ZonedDateTime, written: Instant = now.toInstant()): Tracker {
        val old = turns[id]
        val at = written.toEpochMilli()
        if (choice == Choice.ME || choice == Choice.THEM) {
            require(written <= now.toInstant() && (old == null || at >= old.at))
        }
        val next = when (choice) {
            Choice.ME -> Turn(at, minOf(3, (old?.unanswered ?: 0) + 1))
            Choice.THEM -> Turn(at, 0)
            Choice.SNOOZE -> old?.copy(snoozeUntil = now.plusDays(1).toInstant().toEpochMilli(), done = false)
            Choice.DONE -> old?.copy(done = true, snoozeUntil = null)
            Choice.RESUME -> old?.copy(done = false, snoozeUntil = null)
            Choice.REMOVE -> null
        }
        return if (next == null) copy(turns = turns - id, shown = shown - id)
        else copy(turns = turns + (id to next))
    }

    /**
     * A chat was read, and [unanswered] messages of his end it. The time stays when it says nothing new, so
     * how long someone has waited keeps counting.
     */
    fun chatRead(id: String, unanswered: Int, now: Instant): Tracker {
        val count = unanswered.coerceIn(0, 3)
        val old = turns[id]
        if (old != null && old.unanswered == count && !old.done) return this
        return copy(turns = turns + (id to Turn(maxOf(now.toEpochMilli(), old?.at ?: 0), count)))
    }

    /** He took a reply back to the chat. Taking another one along changes nothing. */
    fun answered(id: String, now: Instant): Tracker =
        if ((turns[id]?.unanswered ?: 0) > 0) this else chatRead(id, 1, now)

    fun plan(now: ZonedDateTime): FollowUpPlan {
        val threads = turns.filterValues { !it.done }.map { (id, turn) -> turn.thread(id) }
        return FollowUpPlanner.build(threads, now)
    }

    /** Keep spent slots even after removal. Only a new local day resets the budget. */
    fun reconcile(ids: Set<String>, now: ZonedDateTime): Tracker {
        val today = now.toLocalDate().toString()
        val remaining = turns.filterKeys { it in ids }
        val seen = if (day == today) shown.intersect(remaining.keys) else emptySet()
        val count = if (day == today) used else 0
        val cleaned = copy(turns = remaining)
        val new = cleaned.plan(now).suggestedFollowUps.map { it.personId }
            .filter { it !in seen && remaining.getValue(it).unanswered < 2 }
            .take((FollowUpPlanner.DEFAULT_DAILY_SUGGESTION_LIMIT - count).coerceAtLeast(0))
        return cleaned.copy(day = today, shown = seen + new, used = count + new.size)
    }
}

internal class Overview(val people: List<Person>, val tracker: Tracker, val now: ZonedDateTime) {
    val plan = tracker.plan(now)
    val byId = people.associateBy { it.id.value }
    val suggestions = plan.groups.values.flatten().filter {
        it.shouldSuggestFollowUp && it.personId in tracker.shown && tracker.turns.getValue(it.personId).unanswered < 2
    }.map { it.personId }.toSet()
    val paused = tracker.turns.filterValues { it.done || (it.snoozeUntil ?: 0) > now.toInstant().toEpochMilli() }
    override fun toString() = "Overview()"
}
