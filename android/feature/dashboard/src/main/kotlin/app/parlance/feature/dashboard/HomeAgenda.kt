package app.parlance.feature.dashboard

import android.content.Context
import android.text.format.DateFormat
import app.parlance.core.occasions.OccasionKind
import app.parlance.core.occasions.Occasions
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Date
import javax.inject.Inject

/** What he could do about something on the home screen. */
enum class AgendaStep { OPEN, GET_READY, WISH, FOLLOW_UP }

/**
 * Something that's coming up, or just was. All of it is personal, so [toString] leaves it out.
 *
 * @property topic what a message about it would bring up.
 */
class AgendaItem internal constructor(
    val key: String,
    val title: String,
    val whenText: String,
    val step: AgendaStep,
    val personId: String?,
    val topic: String?,
) {
    override fun toString(): String = "AgendaItem($step)"
}

/**
 * The home screen's short list: reminders and plans in the next day, birthdays in the next week, holidays
 * he chose, and for two days after a plan, how it went. It only reads, so opening the home screen never
 * shows a notification or moves one.
 */
class HomeAgenda @Inject internal constructor(
    private val center: ReminderCenter,
    @param:ApplicationContext private val context: Context,
) {
    suspend fun items(): List<AgendaItem> {
        val snapshot = center.look()
        val state = snapshot.state?.takeIf { it.showOnHome } ?: return emptyList()
        return agendaOf(state, snapshot.people, snapshot.now).map { it.inWords(snapshot.now) }
    }

    /** He's done with asking how it went. */
    suspend fun close(key: String) {
        center.update { state, _ -> state.copy(closedFollowUps = (state.closedFollowUps - key + key).takeLast(MAX_CLOSED)) }
    }

    private fun AgendaEntry.inWords(now: ZonedDateTime): AgendaItem {
        val day = daysAway(context.resources, at.toLocalDate(), now.toLocalDate())
        val time = if (allDay) {
            day
        } else {
            val clock = DateFormat.getTimeFormat(context).format(Date.from(at.atZone(now.zone).toInstant()))
            context.getString(R.string.dashboard_home_when, day, clock)
        }
        val isBirthday = NoticeKeys.isBirthday(key)
        val name = personName.orEmpty()
        val title = when {
            step == AgendaStep.FOLLOW_UP -> context.getString(R.string.dashboard_home_how_was_it)
            isBirthday -> context.getString(R.string.dashboard_birthday_of, name)
            holiday != null -> context.getString(holidayName(holiday))
            else -> text
        }
        val details = when {
            step == AgendaStep.FOLLOW_UP -> listOf(text, name.takeIf { it !in text })
            isBirthday || holiday != null -> listOf(time)
            else -> listOf(name.takeIf { it !in text }, time)
        }
        return AgendaItem(
            key = key,
            title = title,
            whenText = details.filterNot { it.isNullOrEmpty() }.joinToString(" · "),
            step = step,
            personId = personId,
            topic = when (step) {
                AgendaStep.FOLLOW_UP -> context.getString(R.string.dashboard_home_follow_up_topic, text)
                AgendaStep.WISH -> context.getString(R.string.dashboard_home_wish_topic)
                AgendaStep.OPEN, AgendaStep.GET_READY -> null
            },
        )
    }

    private companion object {
        const val MAX_CLOSED = 50
    }
}

/** An [AgendaItem] before it's put into words. */
internal class AgendaEntry(
    val key: String,
    val step: AgendaStep,
    val at: LocalDateTime,
    val allDay: Boolean,
    val text: String = "",
    val personId: String? = null,
    val personName: String? = null,
    val holiday: OccasionKind? = null,
) {
    override fun toString(): String = "AgendaEntry($step)"
}

private const val SOON_HOURS = 24L
private const val BIRTHDAY_DAYS = 7L
private const val HOLIDAY_DAYS = 3
private const val FOLLOW_UP_DAYS = 2L
private const val MOST_AHEAD = 3

internal fun agendaOf(state: DashboardState, people: List<DashboardPerson>?, now: ZonedDateTime): List<AgendaEntry> {
    val here = now.toLocalDateTime()
    val today = now.toLocalDate()
    val everyone = people.orEmpty()
    val soon = here..here.plusHours(SOON_HOURS)
    val justWas = here.minusDays(FOLLOW_UP_DAYS)..here.minusHours(1)
    val entries = buildList {
        for (reminder in state.reminders) {
            val name = everyone.firstOrNull { it.id == reminder.personId }?.name
            val plan = reminder.plan
            if (plan == null) {
                val at = reminder.dueAt(now.zone).atZone(now.zone).toLocalDateTime()
                if (reminder.enabled && !reminder.done && at in soon) {
                    add(AgendaEntry(reminder.id, AgendaStep.OPEN, at, allDay = false, reminder.text, reminder.personId, name))
                }
                continue
            }
            val at = Instant.ofEpochMilli(plan.at).atZone(now.zone).toLocalDateTime()
            val step = if (at in soon) AgendaStep.GET_READY else if (at in justWas) AgendaStep.FOLLOW_UP else continue
            add(AgendaEntry(reminder.id, step, at, allDay = false, plan.title, reminder.personId, name))
        }
        for (person in everyone) {
            for (event in person.events) {
                val day = event.dayFor()
                val step = when (ChronoUnit.DAYS.between(today, day)) {
                    0L, 1L -> AgendaStep.GET_READY
                    in -FOLLOW_UP_DAYS..-1L -> AgendaStep.FOLLOW_UP
                    else -> continue
                }
                add(AgendaEntry("event:${event.id}", step, day.atStartOfDay(), allDay = true, event.text, person.id, person.name))
            }
            val birthday = person.birthday?.let { WrittenDate(it, null).onOrAfter(today) } ?: continue
            if (birthday > today.plusDays(BIRTHDAY_DAYS)) continue
            val step = if (birthday == today) AgendaStep.WISH else AgendaStep.OPEN
            add(AgendaEntry(NoticeKeys.birthday(person.id), step, birthday.atStartOfDay(), allDay = true, "", person.id, person.name))
        }
        for (day in Occasions().upcoming(today, HOLIDAY_DAYS, state.holidayKinds)) {
            add(AgendaEntry("${NoticeKeys.holiday(day.kind)}:${day.date}", AgendaStep.OPEN, day.date.atStartOfDay(), allDay = true, holiday = day.kind))
        }
    }
    val (over, ahead) = entries.partition { it.step == AgendaStep.FOLLOW_UP }
    // One at a time: the latest thing he hasn't closed.
    val latest = over.filter { it.key !in state.closedFollowUps }.maxByOrNull { it.at }
    return listOfNotNull(latest) + ahead.sortedBy { it.at }.take(MOST_AHEAD)
}

/** Without a year, it's the first such day after the event was written down. */
internal fun PersonEvent.dayFor(): LocalDate = date.onOrAfter(writtenAt.atZone(ZoneOffset.UTC).toLocalDate().minusDays(1))
