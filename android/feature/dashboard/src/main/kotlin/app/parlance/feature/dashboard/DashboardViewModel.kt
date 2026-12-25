package app.parlance.feature.dashboard

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.occasions.OccasionKind
import app.parlance.core.occasions.Occasions
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.launch

internal enum class DashboardPage { HOME, EDITOR, SETTINGS }

internal enum class DashboardNotice { NOT_SAVED, PAST_TIME, TOO_MANY, PERMISSION_DENIED }

/** The reminder being written. Its text is personal, so it lives only here and [toString] leaves it out. */
internal data class ReminderDraft(
    val id: String?,
    val text: String,
    val personId: String?,
    val date: LocalDate,
    val time: LocalTime,
) {
    val at: LocalDateTime get() = date.atTime(time)

    override fun toString(): String = "ReminderDraft(new=${id == null})"
}

/**
 * The dashboard (issue #139). Everything personal is in memory only: nothing goes into saved state
 * or a log. Folding the phone keeps this ViewModel, so a half-written reminder stays.
 */
@HiltViewModel
internal class DashboardViewModel @Inject constructor(private val center: ReminderCenter) : ViewModel() {

    var page by mutableStateOf(DashboardPage.HOME)
        private set
    var loaded by mutableStateOf(false)
        private set
    var state by mutableStateOf<DashboardState?>(null)
        private set
    var lists by mutableStateOf(DashboardLists(emptyList(), emptyList(), emptyList()))
        private set

    /** False when X Vault can't be read. */
    var peopleReadable by mutableStateOf(true)
        private set
    var blocked by mutableStateOf(false)
        private set
    var today: LocalDate by mutableStateOf(LocalDate.now())
        private set

    /** Each holiday's next date, for Settings. */
    var holidayDates by mutableStateOf<Map<OccasionKind, LocalDate>>(emptyMap())
        private set
    var draft by mutableStateOf<ReminderDraft?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var notice by mutableStateOf<DashboardNotice?>(null)
        private set

    /** The reminder Delete is asking about. */
    var deleting by mutableStateOf<String?>(null)
        private set

    private var now: ZonedDateTime = ZonedDateTime.now()

    /** Reads everything again, each time the screen comes to the front. */
    fun refresh() {
        viewModelScope.launch { show(center.refresh()) }
    }

    private fun show(snapshot: DashboardSnapshot) {
        now = snapshot.now
        today = snapshot.now.toLocalDate()
        state = snapshot.state
        blocked = snapshot.blocked
        peopleReadable = snapshot.people != null
        lists = DashboardLists.from(snapshot.state ?: DashboardState(), snapshot.people, snapshot.now)
        holidayDates = Occasions().upcoming(today, HOLIDAY_SEARCH_DAYS, HOLIDAY_KINDS.toSet())
            .groupBy { it.kind }.mapValues { (_, all) -> all.first().date }
        loaded = true
    }

    private fun change(after: () -> Unit = {}, change: (DashboardState, ZonedDateTime) -> DashboardState) {
        notice = null
        viewModelScope.launch { finish(center.update(change), after) }
    }

    private fun finish(update: DashboardUpdate, after: () -> Unit = {}) {
        show(update.snapshot)
        if (update.saved) after() else notice = DashboardNotice.NOT_SAVED
    }

    // Moving around

    /** True if Back stayed inside the dashboard. */
    fun onBack(): Boolean {
        if (page == DashboardPage.HOME) return false
        page = DashboardPage.HOME
        draft = null
        notice = null
        return true
    }

    fun onOpenSettings() {
        notice = null
        page = DashboardPage.SETTINGS
    }

    // Notifications

    fun onTurnOn() = change { state, now -> state.turnedOn(now) }

    fun onTurnOff() = change { state, _ -> state.copy(notificationsOn = false) }

    fun onPermissionDenied() {
        notice = DashboardNotice.PERMISSION_DENIED
    }

    fun onMutePerson(personId: String, muted: Boolean) =
        change { state, now -> state.withPersonMuted(personId, muted, now) }

    fun onShowDetails(show: Boolean) = change { state, _ -> state.copy(showDetails = show) }

    fun onShowOnHome(show: Boolean) = change { state, _ -> state.copy(showOnHome = show) }

    fun onQuietHours(on: Boolean) = change { state, _ -> state.copy(quietHoursOn = on) }

    fun onQuietStart(time: LocalTime) = change { state, _ -> state.copy(quietStartMinute = time.toSecondOfDay() / 60) }

    fun onQuietEnd(time: LocalTime) = change { state, _ -> state.copy(quietEndMinute = time.toSecondOfDay() / 60) }

    fun onDailyLimit(limit: Int) = change { state, _ -> state.copy(dailyLimit = limit) }

    fun onBirthdays(on: Boolean) = change { state, _ -> state.copy(birthdaysOn = on) }

    fun onBirthdayEarly(days: Int) = change { state, _ -> state.copy(birthdayEarlyDays = days) }

    fun onHoliday(kind: OccasionKind, on: Boolean) =
        change { state, _ -> state.copy(holidays = if (on) state.holidays + kind.name else state.holidays - kind.name) }

    // Writing a reminder

    fun onAdd(personId: String? = null) {
        openEditor(ReminderDraft(null, "", personId, today.plusDays(1), DAY_NOTICE_TIME))
    }

    /** A reminder about something in Coming up: that morning, unless that's past already. */
    fun onAddFor(item: UpcomingItem) {
        val date = if (item.day.atTime(DAY_NOTICE_TIME) > now.toLocalDateTime()) item.day else today.plusDays(1)
        openEditor(ReminderDraft(null, item.eventText.orEmpty().take(MAX_REMINDER_TEXT), item.personId, date, DAY_NOTICE_TIME))
    }

    fun onEdit(id: String) {
        val stored = state?.reminders?.firstOrNull { it.id == id } ?: return
        val due = stored.dueAt(now.zone).atZone(now.zone).toLocalDateTime()
        openEditor(ReminderDraft(id, stored.text, stored.personId, due.toLocalDate(), due.toLocalTime().withSecond(0).withNano(0)))
    }

    private fun openEditor(new: ReminderDraft) {
        notice = null
        draft = new
        page = DashboardPage.EDITOR
    }

    fun onText(text: String) = edit { it.copy(text = text.take(MAX_REMINDER_TEXT)) }

    fun onPerson(personId: String?) = edit { it.copy(personId = personId) }

    fun onDate(date: LocalDate) = edit { it.copy(date = date) }

    fun onTime(time: LocalTime) = edit { it.copy(time = time) }

    private fun edit(change: (ReminderDraft) -> ReminderDraft) {
        notice = null
        draft = draft?.let(change)
    }

    fun onSave() {
        val written = draft ?: return
        if (saving || written.text.isBlank()) return
        saving = true
        viewModelScope.launch {
            var problem: DashboardNotice? = null
            val update = center.update { state, now ->
                problem = when {
                    written.at <= now.toLocalDateTime() -> DashboardNotice.PAST_TIME
                    written.id == null && state.reminders.size >= MAX_REMINDERS -> DashboardNotice.TOO_MANY
                    else -> null
                }
                if (problem != null) state else state.withWritten(written)
            }
            saving = false
            if (problem != null) {
                show(update.snapshot)
                notice = problem
            } else {
                finish(update) {
                    written.id?.let(center::clearNotification)
                    onBack()
                }
            }
        }
    }

    private fun DashboardState.withWritten(written: ReminderDraft): DashboardState {
        val reminder = StoredReminder(
            id = written.id ?: UUID.randomUUID().toString(),
            personId = written.personId,
            text = written.text.trim(),
            at = written.at.toString(),
        )
        return copy(reminders = reminders.filterNot { it.id == reminder.id } + reminder)
    }

    // Reminders in the list

    /** Turning on one whose time has passed opens it instead, to choose a new time. */
    fun onTurnReminder(id: String, on: Boolean) {
        val stored = state?.reminders?.firstOrNull { it.id == id } ?: return
        if (on && stored.dueAt(now.zone) <= now.toInstant()) return onEdit(id)
        change(after = { center.clearNotification(id) }) { state, _ ->
            state.withReminder(id) { it.copy(enabled = on, done = false) }
        }
    }

    fun onSnooze(id: String, step: SnoozeStep) {
        notice = null
        viewModelScope.launch { finish(center.snooze(id, step)) }
    }

    fun onAskDelete(id: String) {
        deleting = id
    }

    fun onDismissDelete() {
        deleting = null
    }

    fun onConfirmDelete() {
        val id = deleting ?: return
        deleting = null
        change(after = { center.clearNotification(id) }) { state, _ ->
            state.copy(reminders = state.reminders.filterNot { it.id == id })
        }
    }

    private companion object {
        /** Easter can be up to 385 days after the last one. */
        const val HOLIDAY_SEARCH_DAYS = 400
    }
}
