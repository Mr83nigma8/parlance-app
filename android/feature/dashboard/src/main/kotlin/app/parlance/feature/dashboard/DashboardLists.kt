package app.parlance.feature.dashboard

import app.parlance.core.occasions.OccasionKind
import app.parlance.core.occasions.Occasions
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Something in Coming up. Its text and name are personal, so [toString] leaves them out. */
internal data class UpcomingItem(
    val key: String,
    val day: LocalDate,
    val personId: String? = null,
    val personName: String? = null,
    val holiday: OccasionKind? = null,
    val eventText: String? = null,
) {
    override fun toString(): String = "UpcomingItem"
}

/** WAITING: quiet hours or the daily limit are holding its notification. PAST: shown, or missed while notifications were off. */
internal enum class ReminderStatus { ON, SNOOZED, WAITING, OFF, PAST }

/** @property personMissing it's for someone who's no longer in People. */
internal data class ReminderItem(
    val id: String,
    val text: String,
    val personName: String?,
    val personMissing: Boolean,
    val at: LocalDateTime,
    val status: ReminderStatus,
) {
    override fun toString(): String = "ReminderItem($status)"
}

/** @property nextText the owner's own reminder, or null when what's next is their birthday. */
internal data class PersonItem(
    val id: String,
    val name: String,
    val nextAt: LocalDateTime?,
    val nextText: String?,
    val birthdayUnclear: Boolean,
    val muted: Boolean,
) {
    override fun toString(): String = "PersonItem($id)"
}

/** The dashboard's three lists. */
internal class DashboardLists(val upcoming: List<UpcomingItem>, val reminders: List<ReminderItem>, val people: List<PersonItem>) {
    override fun toString(): String = "DashboardLists(${upcoming.size}, ${reminders.size}, ${people.size})"

    companion object {
        const val UPCOMING_DAYS = 60

        fun from(state: DashboardState, people: List<DashboardPerson>?, now: ZonedDateTime): DashboardLists {
            val today = now.toLocalDate()
            val everyone = people.orEmpty()
            val reminders = state.reminders.map { it.toItem(state, people, now) }
            val active = setOf(ReminderStatus.ON, ReminderStatus.SNOOZED, ReminderStatus.WAITING)
            val order = listOf(active, setOf(ReminderStatus.OFF), setOf(ReminderStatus.PAST))
            return DashboardLists(
                upcoming = upcoming(state, everyone, today),
                reminders = order.flatMap { group ->
                    val some = reminders.filter { it.status in group }.sortedBy { it.at }
                    if (ReminderStatus.PAST in group) some.reversed() else some
                },
                people = everyone.map { person ->
                    val own = state.reminders.zip(reminders).filter { (stored, item) -> stored.personId == person.id && item.status in active }
                        .map { it.second }.minByOrNull { it.at }
                    val birthday = person.birthday?.let { WrittenDate(it, null).onOrAfter(today).atTime(DAY_NOTICE_TIME) }
                    val birthdayFirst = birthday != null && (own == null || birthday < own.at)
                    PersonItem(
                        id = person.id,
                        name = person.name,
                        nextAt = if (birthdayFirst) birthday else own?.at,
                        nextText = if (birthdayFirst) null else own?.text,
                        birthdayUnclear = person.birthdayUnclear,
                        muted = person.id in state.mutedPeople,
                    )
                }.sortedWith(compareBy<PersonItem, LocalDateTime?>(nullsLast()) { it.nextAt }.thenBy { it.name.lowercase() }),
            )
        }

        private fun upcoming(state: DashboardState, people: List<DashboardPerson>, today: LocalDate): List<UpcomingItem> {
            val last = today.plusDays(UPCOMING_DAYS.toLong())
            val birthdays = people.mapNotNull { person ->
                person.birthday?.let {
                    UpcomingItem(NoticeKeys.birthday(person.id), WrittenDate(it, null).onOrAfter(today), person.id, person.name)
                }
            }
            val events = people.flatMap { person ->
                person.events.map { event ->
                    // Without a year, it's the first such day after the event was written down.
                    val day = event.date.onOrAfter(event.writtenAt.atZone(ZoneOffset.UTC).toLocalDate().minusDays(1))
                    UpcomingItem("event:${event.id}", day, person.id, person.name, eventText = event.text)
                }
            }
            val holidays = Occasions().upcoming(today, UPCOMING_DAYS + 1, state.holidayKinds)
                .map { UpcomingItem("${NoticeKeys.holiday(it.kind)}:${it.date}", it.date, holiday = it.kind) }
            return (birthdays + events + holidays).filter { it.day in today..last }.sortedBy { it.day }
        }

        private fun StoredReminder.toItem(state: DashboardState, people: List<DashboardPerson>?, now: ZonedDateTime): ReminderItem {
            val due = dueAt(now.zone)
            val overdue = due <= now.toInstant()
            val name = personId?.let { id -> people?.firstOrNull { it.id == id }?.name }
            return ReminderItem(
                id = id,
                text = text,
                personName = name,
                personMissing = personId != null && people != null && name == null,
                at = due.atZone(now.zone).toLocalDateTime(),
                status = when {
                    done -> ReminderStatus.PAST
                    !enabled -> ReminderStatus.OFF
                    overdue && state.notificationsOn && personId !in state.mutedPeople -> ReminderStatus.WAITING
                    overdue -> ReminderStatus.PAST
                    snoozedUntil != null -> ReminderStatus.SNOOZED
                    else -> ReminderStatus.ON
                },
            )
        }
    }
}
