package app.parlance.core.reminders

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.Year
import java.time.ZonedDateTime

enum class ReminderKind { BIRTHDAY, EVENT, FOLLOW_UP, CUSTOM }

/**
 * Supply opaque IDs only. Set [snoozedUntil] for a pending occurrence and clear it on delivery.
 * For birthdays this identifies a snoozed anniversary that should fire before the next annual one.
 * A snooze stays at the same instant across a zone change.
 */
data class Reminder(
    val id: String,
    val personId: String,
    val timing: ReminderTime,
    val enabled: Boolean = true,
    val snoozedUntil: Instant? = null,
) {
    init {
        require(id.isNotBlank() && personId.isNotBlank())
    }

    override fun toString(): String = "Reminder(kind=${timing.kind}, enabled=$enabled)"
}

/** The caller chooses the notification wording. Keep personal details out of the result. */
data class ScheduledReminder(
    val fireAt: Instant,
    val kind: ReminderKind,
    val reminderId: String,
    val personId: String,
) {
    override fun toString(): String = "ScheduledReminder(kind=$kind)"
}

sealed class ReminderTime(val kind: ReminderKind) {
    /** [daysBefore] counts local calendar days. A missing birth year is fine, even for February 29. */
    class Birthday(
        val monthDay: MonthDay,
        val birthYear: Int? = null,
        val at: LocalTime = LocalTime.of(10, 0),
        val daysBefore: Int = 0,
    ) : ReminderTime(ReminderKind.BIRTHDAY) {
        init {
            require(daysBefore >= 0)
            require(birthYear == null || Year.of(birthYear).isValidMonthDay(monthDay))
        }
    }

    /** Keep the chosen wall time when travelling. The advance notice is elapsed time. */
    class Event(val at: ZonedDateTime, val lead: Duration = Duration.ZERO) : ReminderTime(ReminderKind.EVENT) {
        init {
            require(!lead.isNegative)
        }
    }

    class FollowUp(val at: LocalDateTime) : ReminderTime(ReminderKind.FOLLOW_UP)

    /** [lastMessageAt] is the owner's outgoing message. A reply at or after it cancels the reminder. */
    class IfNoReply(
        val lastMessageAt: ZonedDateTime,
        val days: Int,
        val lastReplyAt: Instant? = null,
    ) : ReminderTime(ReminderKind.FOLLOW_UP) {
        init {
            require(days > 0)
        }
    }

    class Custom(val at: LocalDateTime) : ReminderTime(ReminderKind.CUSTOM)
}

/** Start inclusive, end exclusive. Equal endpoints turn quiet hours off. */
data class QuietHours(val start: LocalTime, val end: LocalTime) {
    internal operator fun contains(time: LocalTime): Boolean = when {
        start < end -> time >= start && time < end
        start > end -> time >= start || time < end
        else -> false
    }
}
