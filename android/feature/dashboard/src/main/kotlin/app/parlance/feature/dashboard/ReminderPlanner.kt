package app.parlance.feature.dashboard

import app.parlance.core.occasions.OccasionKind
import app.parlance.core.occasions.Occasions
import app.parlance.core.reminders.Reminder
import app.parlance.core.reminders.ReminderScheduler
import app.parlance.core.reminders.ReminderTime
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZonedDateTime

/** Names for notifications, made only from opaque IDs and holiday names. */
internal object NoticeKeys {
    private const val BIRTHDAY = "birthday:"
    private const val BIRTHDAY_EARLY = "birthday-early:"
    private const val HOLIDAY = "holiday:"

    fun birthday(personId: String): String = BIRTHDAY + personId

    fun birthdayEarly(personId: String): String = BIRTHDAY_EARLY + personId

    fun holiday(kind: OccasionKind): String = HOLIDAY + kind.name

    fun isBirthday(key: String): Boolean = key.startsWith(BIRTHDAY) || key.startsWith(BIRTHDAY_EARLY)

    fun personOf(key: String): String? = if (isBirthday(key)) key.substringAfter(':') else null

    fun holidayOf(key: String): OccasionKind? =
        if (key.startsWith(HOLIDAY)) HOLIDAY_KINDS.firstOrNull { it.name == key.removePrefix(HOLIDAY) } else null
}

/** One notification to show now. [key] is a reminder's ID or one of [NoticeKeys]; [day] is the birthday or holiday. */
internal data class Notice(val key: String, val personId: String?, val day: LocalDate?) {
    override fun toString(): String = "Notice"
}

/** What to show now, and when to look again. */
internal class ReminderPlan(val due: List<Notice>, val nextAt: Instant, val plannedDays: Map<String, Long>)

/** The time birthdays and holidays are announced, and the time of the daily look for new birthdays. */
internal val DAY_NOTICE_TIME: LocalTime = LocalTime.of(10, 0)

/**
 * Works out what's due, with `:core:reminders` applying quiet hours, the daily limit and muted
 * people. Something whose time has passed and that hasn't been shown is due now, however late the
 * alarm, so nothing is lost when Android delays it or the phone was off.
 *
 * Birthdays go to the scheduler as single days rather than as its yearly birthday, because
 * Parlance remembers which day it showed: setting the clock back or flying west never repeats one.
 */
internal object ReminderPlanner {
    private const val NOBODY = "nobody"

    /** A day marked shown this far ahead comes from a phone clock that was wrong for a while. */
    private const val CLOCK_WAS_WRONG_DAYS = 30L

    private class Pending(val id: String, val notice: Notice, val dueAt: Instant)

    /** @param birthdays by person ID, or null if X Vault couldn't be read just now. */
    fun plan(state: DashboardState, birthdays: Map<String, MonthDay>?, now: ZonedDateTime): ReminderPlan {
        val instant = now.toInstant()
        val pending = (ownReminders(state, now) + days(state, birthdays.orEmpty(), now) + snoozedDays(state, now)).sortedBy { it.dueAt }
        val byId = pending.associateBy { it.id }
        val scheduled = ReminderScheduler(Clock.fixed(instant, now.zone)).plan(
            reminders = pending.map { item ->
                Reminder(
                    id = item.id,
                    personId = item.notice.personId ?: NOBODY,
                    timing = ReminderTime.Custom(item.dueAt.atZone(now.zone).toLocalDateTime()),
                    // Overdue means due now. Otherwise this is the same instant, exact even in a repeated hour.
                    snoozedUntil = maxOf(item.dueAt, instant),
                )
            },
            quietHours = state.quietHours,
            dailyLimit = state.dailyLimit,
            firedToday = if (state.countedDay == now.toLocalDate().toEpochDay()) state.countedNotices else 0,
            mutedPersonIds = state.mutedPeople,
        )
        val (due, later) = scheduled.partition { it.fireAt <= instant }
        val planned = later.map { byId.getValue(it.reminderId) }
            .filter { it.notice.day != null && it.id == it.notice.key }
            .associate { it.id to it.notice.day!!.toEpochDay() }
        val unknown = if (birthdays == null) state.plannedDays.filterKeys(NoticeKeys::isBirthday) else emptyMap()
        val lookAgain = if (birthdays == null) instant.plusSeconds(RETRY_SECONDS) else nextDailyLook(now)
        return ReminderPlan(
            due = due.map { byId.getValue(it.reminderId).notice }.distinctBy { it.key },
            nextAt = minOf(lookAgain, later.minOfOrNull { it.fireAt } ?: lookAgain),
            plannedDays = unknown + planned,
        )
    }

    private fun ownReminders(state: DashboardState, now: ZonedDateTime): List<Pending> =
        state.reminders.filter { it.enabled && !it.done }
            .map { Pending(it.id, Notice(it.id, it.personId, day = null), it.dueAt(now.zone)) }

    private fun days(state: DashboardState, birthdays: Map<String, MonthDay>, now: ZonedDateTime): List<Pending> = buildList {
        if (state.birthdaysOn) {
            for ((personId, monthDay) in birthdays) {
                // February 29 becomes February 28 in other years.
                add(day(state, NoticeKeys.birthday(personId), personId, daysBefore = 0, now) { monthDay.atYear(it) })
                if (state.birthdayEarlyDays > 0) {
                    val early = state.birthdayEarlyDays.toLong()
                    add(day(state, NoticeKeys.birthdayEarly(personId), personId, early, now) { monthDay.atYear(it) })
                }
            }
        }
        for (kind in state.holidayKinds) {
            add(day(state, NoticeKeys.holiday(kind), null, kind.leadDays.toLong(), now) { holiday(kind, it) })
        }
    }

    private fun snoozedDays(state: DashboardState, now: ZonedDateTime): List<Pending> =
        state.snoozedDays.map { (key, snooze) ->
            val notice = Notice(key, NoticeKeys.personOf(key), LocalDate.ofEpochDay(snooze.day))
            Pending("snoozed:$key", notice, Instant.ofEpochMilli(snooze.until))
        }

    /** The next of a yearly day that hasn't been dealt with. */
    private fun day(
        state: DashboardState,
        key: String,
        personId: String?,
        daysBefore: Long,
        now: ZonedDateTime,
        inYear: (Int) -> LocalDate,
    ): Pending {
        val today = now.toLocalDate()
        val shown = state.shownDays[key]?.takeIf { it <= today.toEpochDay() + CLOCK_WAS_WRONG_DAYS }
        // An early notice is pointless on the day itself, when the notice for the day comes.
        val first = if (key == personId?.let(NoticeKeys::birthdayEarly)) today.plusDays(1) else today
        val planned = state.plannedDays[key]
        val day = generateSequence(today.year - 1) { it + 1 }.map(inYear).first { day ->
            val held = planned == day.toEpochDay() && daysBefore == 0L && day >= today.minusDays(LATE_DAYS)
            (day >= first || held) && (shown == null || day.toEpochDay() > shown)
        }
        return Pending(key, Notice(key, personId, day), day.minusDays(daysBefore).atTime(DAY_NOTICE_TIME).atZone(now.zone).toInstant())
    }

    private fun nextDailyLook(now: ZonedDateTime): Instant {
        val today = now.toLocalDate().atTime(DAY_NOTICE_TIME).atZone(now.zone)
        return (if (today > now) today else now.toLocalDate().plusDays(1).atTime(DAY_NOTICE_TIME).atZone(now.zone)).toInstant()
    }

    private const val RETRY_SECONDS = 3_600L
}

internal fun holiday(kind: OccasionKind, year: Int): LocalDate = Occasions.holidays(year).first { it.kind == kind }.date
