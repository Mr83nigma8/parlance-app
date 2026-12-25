package app.parlance.feature.dashboard

import app.parlance.core.occasions.OccasionKind
import app.parlance.core.reminders.QuietHours
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.serialization.Serializable

/**
 * A reminder the owner set. It holds the person's ID, never their name. [text] is personal, so
 * [toString] leaves it out.
 *
 * @property at the local date and time he chose, as ISO text. It stays the same wall time in another time zone.
 * @property done its notification was shown, or its time passed while notifications were off.
 * @property snoozedUntil epoch milliseconds: replaces [at] until it's shown.
 * @property plan what it's a reminder of, when it came from Plan finder.
 */
@Serializable
internal data class StoredReminder(
    val id: String,
    val personId: String?,
    val text: String,
    val at: String,
    val enabled: Boolean = true,
    val done: Boolean = false,
    val snoozedUntil: Long? = null,
    val plan: StoredPlan? = null,
) {
    fun dueAt(zone: ZoneId): Instant =
        snoozedUntil?.let(Instant::ofEpochMilli) ?: LocalDateTime.parse(at).atZone(zone).toInstant()

    override fun toString(): String = "StoredReminder(enabled=$enabled, done=$done)"
}

/** A plan found in a chat: what it is and when it starts, in epoch milliseconds. [title] is personal. */
@Serializable
internal data class StoredPlan(val title: String, val at: Long) {
    override fun toString(): String = "StoredPlan"
}

/** A birthday or holiday notification he snoozed. [day] is the birthday or holiday itself. */
@Serializable
internal data class SnoozedDay(val until: Long, val day: Long)

/**
 * Everything the dashboard keeps, in one encrypted file. Days are epoch days, and keys are the
 * [NoticeKeys] of birthdays and holidays.
 *
 * @property shownDays the latest birthday or holiday already dealt with, so none is shown twice.
 * @property plannedDays the ones that have been scheduled, so one held past its day (by the daily
 *   limit, or a phone that was off) still comes, up to [LATE_DAYS] late.
 * @property showOnHome what's coming up also shows on the home screen.
 * @property closedFollowUps plans whose How did it go? he answered or closed, latest last.
 */
@Serializable
internal data class DashboardState(
    val reminders: List<StoredReminder> = emptyList(),
    val notificationsOn: Boolean = false,
    val showDetails: Boolean = false,
    val quietHoursOn: Boolean = true,
    val quietStartMinute: Int = 22 * 60,
    val quietEndMinute: Int = 8 * 60,
    val dailyLimit: Int = 5,
    val birthdaysOn: Boolean = true,
    val birthdayEarlyDays: Int = 3,
    val holidays: Set<String> = emptySet(),
    val mutedPeople: Set<String> = emptySet(),
    val shownDays: Map<String, Long> = emptyMap(),
    val plannedDays: Map<String, Long> = emptyMap(),
    val snoozedDays: Map<String, SnoozedDay> = emptyMap(),
    val countedDay: Long = 0,
    val countedNotices: Int = 0,
    val showOnHome: Boolean = true,
    val closedFollowUps: List<String> = emptyList(),
) {
    val quietHours: QuietHours?
        get() = if (quietHoursOn) QuietHours(minuteOfDay(quietStartMinute), minuteOfDay(quietEndMinute)) else null

    val holidayKinds: Set<OccasionKind> get() = HOLIDAY_KINDS.filterTo(mutableSetOf()) { it.name in holidays }

    override fun toString(): String = "DashboardState(${reminders.size} reminders, notificationsOn=$notificationsOn)"
}

internal const val MAX_REMINDERS = 200
internal const val MAX_REMINDER_TEXT = 200
internal const val LATE_DAYS = 2L

/** The holidays `:core:occasions` knows. Milestones need start dates that Parlance doesn't keep. */
internal val HOLIDAY_KINDS: List<OccasionKind> = OccasionKind.entries.takeWhile { it != OccasionKind.ONE_MONTH }

internal fun minuteOfDay(minute: Int): LocalTime = LocalTime.of(minute / 60 % 24, minute % 60)

internal enum class SnoozeStep { HOUR, DAY, WEEK }

/** When quiet hours hold a reminder set for [time], the time it comes instead. */
internal fun QuietHours?.heldUntil(time: LocalTime): LocalTime? {
    if (this == null || start == end) return null
    val quiet = if (start < end) time >= start && time < end else time >= start || time < end
    return if (quiet) end else null
}

/**
 * Turns notifications on without a burst of old ones: reminders whose time passed while they were
 * off count as done.
 */
internal fun DashboardState.turnedOn(now: ZonedDateTime): DashboardState =
    copy(notificationsOn = true, plannedDays = emptyMap(), snoozedDays = emptyMap()).withMissedDone(now) { true }

internal fun DashboardState.withPersonMuted(personId: String, muted: Boolean, now: ZonedDateTime): DashboardState =
    if (muted) copy(mutedPeople = mutedPeople + personId)
    else copy(mutedPeople = mutedPeople - personId).withMissedDone(now) { it.personId == personId }

private fun DashboardState.withMissedDone(now: ZonedDateTime, which: (StoredReminder) -> Boolean): DashboardState =
    withReminders { if (which(it) && it.dueAt(now.zone) <= now.toInstant()) it.copy(done = true, snoozedUntil = null) else it }

internal fun DashboardState.withReminder(id: String, change: (StoredReminder) -> StoredReminder): DashboardState =
    withReminders { if (it.id == id) change(it) else it }

private fun DashboardState.withReminders(change: (StoredReminder) -> StoredReminder): DashboardState =
    copy(reminders = reminders.map(change))

/**
 * Snoozes a reminder, or a birthday or holiday notification, from its own time or from now,
 * whichever is later.
 */
internal fun DashboardState.snoozed(key: String, step: SnoozeStep, now: ZonedDateTime): DashboardState {
    fun after(from: ZonedDateTime): Long = when (step) {
        SnoozeStep.HOUR -> from.plusHours(1)
        SnoozeStep.DAY -> from.plusDays(1)
        SnoozeStep.WEEK -> from.plusWeeks(1)
    }.toInstant().toEpochMilli()

    if (reminders.any { it.id == key }) {
        return withReminder(key) { reminder ->
            val due = reminder.dueAt(now.zone).atZone(now.zone)
            reminder.copy(enabled = true, done = false, snoozedUntil = after(if (due > now) due else now))
        }
    }
    val day = shownDays[key] ?: return this
    return copy(snoozedDays = snoozedDays + (key to SnoozedDay(after(now), day)))
}

/** What the owner sees after [plan]'s due notices were dealt with. [counted] is false when Android blocked them. */
internal fun DashboardState.after(plan: ReminderPlan, now: ZonedDateTime, counted: Boolean): DashboardState {
    val today = now.toLocalDate().toEpochDay()
    val shown = plan.due.map { it.key }.toSet()
    val days = plan.due.mapNotNull { notice -> notice.day?.let { notice.key to it.toEpochDay() } }
    val before = if (countedDay == today) countedNotices else 0
    val added = if (counted) plan.due.size else 0
    return copy(
        reminders = reminders.map { if (it.id in shown) it.copy(done = true, snoozedUntil = null) else it },
        shownDays = (shownDays + days).filterValues { it > today - KEEP_SHOWN_DAYS },
        plannedDays = plan.plannedDays,
        // A snooze ends when it's shown, and not when next year's notice with the same key is.
        snoozedDays = snoozedDays.filterNot { (key, snooze) -> plan.due.any { it.key == key && it.day?.toEpochDay() == snooze.day } },
        countedDay = if (added > 0) today else countedDay,
        countedNotices = if (added > 0) before + added else countedNotices,
    )
}

private const val KEEP_SHOWN_DAYS = 800L
