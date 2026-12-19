package app.parlance.core.reminders

import java.time.Clock
import java.time.ZonedDateTime

/** Plans one occurrence per reminder. It reads the clock once per plan and retains no caller data. */
class ReminderScheduler(private val clock: Clock) {
    /**
     * Pass pending reminders in a stable order. Return the next fire times at or after now.
     * Replan in the new clock zone after travel. Keep any deferred fire times when persisting the
     * plan, remove delivered one-shots, and pass the number already delivered on today's local date.
     *
     * Earlier deadlines take priority. Equal deadlines keep input order. A full day pushes the
     * remaining queue to the first non-quiet time on the next local date. A zero limit pauses all.
     */
    fun plan(
        reminders: List<Reminder>,
        quietHours: QuietHours? = null,
        dailyLimit: Int = Int.MAX_VALUE,
        firedToday: Int = 0,
        mutedPersonIds: Set<String> = emptySet(),
    ): List<ScheduledReminder> {
        require(dailyLimit >= 0 && firedToday >= 0)
        if (dailyLimit == 0) return emptyList()

        val now = ZonedDateTime.now(clock)
        val pending = reminders.mapNotNull { reminder ->
            if (!reminder.enabled || reminder.personId in mutedPersonIds) return@mapNotNull null
            next(reminder, now, quietHours)
        }.sortedWith(compareBy({ it.allowedAt.toInstant() }, { it.due.toInstant() }))

        // A single forward pass keeps overflow ahead of later arrivals, even across several days.
        var previous = now
        var used = firedToday
        return pending.map { item ->
            var fire = if (item.allowedAt.isBefore(previous)) previous else item.allowedAt
            if (fire.toLocalDate() != previous.toLocalDate()) used = 0
            if (used >= dailyLimit) {
                val tomorrow = fire.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                fire = outsideQuietHours(tomorrow, quietHours)
                used = 0
            }
            previous = fire
            used++
            val reminder = item.reminder
            ScheduledReminder(fire.toInstant(), reminder.timing.kind, reminder.id, reminder.personId)
        }
    }

    private class Pending(val reminder: Reminder, val due: ZonedDateTime, val allowedAt: ZonedDateTime)

    private fun next(reminder: Reminder, now: ZonedDateTime, quiet: QuietHours?): Pending? {
        fun candidate(due: ZonedDateTime): Pending? {
            val allowed = outsideQuietHours(due, quiet)
            return if (allowed.isBefore(now)) null else Pending(reminder, due, allowed)
        }

        val zone = now.zone
        val snooze = reminder.snoozedUntil?.atZone(zone)
        // Resolve local times using java.time: shift a missing hour forward by the gap and take
        // the earlier occurrence of a repeated hour unless the event specifies its offset.
        val due = when (val time = reminder.timing) {
            is ReminderTime.Birthday -> {
                // A snoozed birthday is an outstanding occurrence, not next year's anniversary.
                if (snooze != null) candidate(snooze)?.let { return it }
                return nextBirthday(reminder, time, now, quiet)
            }
            is ReminderTime.Event -> time.at.withZoneSameLocal(zone).minus(time.lead)
            is ReminderTime.FollowUp -> time.at.atZone(zone)
            is ReminderTime.IfNoReply -> {
                if (time.lastReplyAt != null && time.lastReplyAt >= time.lastMessageAt.toInstant()) return null
                time.lastMessageAt.toLocalDateTime().plusDays(time.days.toLong()).atZone(zone)
            }
            is ReminderTime.Custom -> time.at.atZone(zone)
        }
        return candidate(if (snooze != null && snooze.isAfter(due)) snooze else due)
    }

    private fun nextBirthday(
        reminder: Reminder,
        birthday: ReminderTime.Birthday,
        now: ZonedDateTime,
        quiet: QuietHours?,
    ): Pending {
        val lead = birthday.daysBefore.toLong()
        // Yesterday may still be in overnight quiet hours. Add the lead before picking the
        // anniversary year, because a January birthday can have a December reminder.
        val firstYear = now.toLocalDate().minusDays(1).plusDays(lead).year
        var year = maxOf(firstYear, birthday.birthYear ?: firstYear)
        while (true) {
            // MonthDay.atYear maps February 29 to February 28 in a non-leap year.
            val day = birthday.monthDay.atYear(year).minusDays(lead)
            val due = day.atTime(birthday.at).atZone(now.zone)
            val allowed = outsideQuietHours(due, quiet)
            if (!allowed.isBefore(now)) return Pending(reminder, due, allowed)
            year++
        }
    }

    private fun outsideQuietHours(due: ZonedDateTime, quiet: QuietHours?): ZonedDateTime {
        if (quiet == null) return due
        var time = due
        while (time.toLocalTime() in quiet) {
            val date = if (time.toLocalTime() < quiet.end) time.toLocalDate() else time.toLocalDate().plusDays(1)
            val end = date.atTime(quiet.end)
            val change = time.zone.rules.getTransition(end)
            time = if (change != null && change.isGap) {
                // No wall time exists at the boundary. Quiet ends as soon as the gap is over.
                change.dateTimeAfter.atZone(time.zone)
            } else {
                // In the second copy of a repeated hour, never move back to the first copy.
                ZonedDateTime.ofLocal(end, time.zone, time.offset)
            }
        }
        return time
    }
}
