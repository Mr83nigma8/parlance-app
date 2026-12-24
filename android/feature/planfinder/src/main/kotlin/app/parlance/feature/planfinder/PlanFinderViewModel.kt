package app.parlance.feature.planfinder

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import app.parlance.core.timeparse.PlanCategory
import app.parlance.feature.planfinder.di.PlanFinderClock
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

/** Non-sensitive transient notices shown on the Plan finder screen. */
internal enum class PlanFinderNotice {
    OPENED_CALENDAR,
    NO_CALENDAR_APP,
    CLIPBOARD_EMPTY,
    REMINDER_SENT,
    REMINDER_FAILED,
}

/**
 * Holds pasted message text, detected time mentions, and the editable calendar draft strictly in
 * memory across configuration changes and folding. Nothing is saved to disk or SavedStateHandle;
 * [clear] and [onCleared] drop all pasted text and draft fields.
 */
@HiltViewModel
internal class PlanFinderViewModel @Inject constructor(
    private val clock: PlanFinderClock,
) : ViewModel() {

    private var initialTextApplied: Boolean = false

    var messageText: String by mutableStateOf("")
        private set

    var items: List<DetectedPlanItem> by mutableStateOf(emptyList())
        private set

    var selectedIndex: Int? by mutableStateOf(null)
        private set

    var draft: CalendarEventDraft by mutableStateOf(CalendarEventDraft())
        private set

    var resolution: DraftResolution? by mutableStateOf(null)
        private set

    var notice: PlanFinderNotice? by mutableStateOf(null)
        private set

    val selectedItem: DetectedPlanItem?
        get() = selectedIndex?.let { idx -> items.firstOrNull { it.index == idx } }

    /**
     * Applies [initialText] at most once per screen entry, strictly in memory (never saved state).
     * Re-entering composition after folding/unfolding or clearing will not re-populate it.
     */
    fun applyInitialTextOnce(initialText: String?) {
        if (initialTextApplied) return
        initialTextApplied = true
        if (!initialText.isNullOrBlank() && messageText.isBlank()) {
            onMessageTextChange(initialText)
        }
    }

    fun dismissNotice() {
        notice = null
    }

    fun onClipboardEmpty() {
        notice = PlanFinderNotice.CLIPBOARD_EMPTY
    }

    fun onCalendarOpened() {
        notice = PlanFinderNotice.OPENED_CALENDAR
    }

    fun onNoCalendarApp() {
        notice = PlanFinderNotice.NO_CALENDAR_APP
    }

    fun onReminderAnswer(added: Boolean) {
        notice = if (added) PlanFinderNotice.REMINDER_SENT else PlanFinderNotice.REMINDER_FAILED
    }

    fun onMessageTextChange(text: String) {
        messageText = text
        notice = null
        val now = safeNow()
        val found = try {
            PlanFinderLogic.analyze(text, now)
        } catch (_: LinkageError) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        items = found
        if (found.isEmpty()) {
            selectedIndex = null
            draft = CalendarEventDraft()
            resolution = null
        } else {
            val chosen = found.firstOrNull { it.category != null } ?: found.first()
            selectItem(chosen.index)
        }
    }

    fun selectItem(index: Int) {
        val chosen = items.firstOrNull { it.index == index } ?: return
        selectedIndex = index
        draft = PlanFinderLogic.draftFromItem(chosen, defaultTitleFor(chosen.category))
        recomputeResolution()
    }

    fun chooseAmbiguousDate(date: LocalDate) {
        onDatePicked(date)
    }

    fun onTitleChange(value: String) {
        draft = draft.copy(title = value)
        recomputeResolution()
    }

    fun onDatePicked(date: LocalDate) {
        draft = draft.copy(dateText = date.toString())
        recomputeResolution()
    }

    fun onStartTimePicked(time: LocalTime) {
        val currentEnd = PlanFinderLogic.parseLocalTime(draft.endTimeText)
        val crossesMidnight = currentEnd != null && time.hour >= 20 && currentEnd.hour <= 5
        val adjustedEnd = if (currentEnd == null || (!currentEnd.isAfter(time) && !crossesMidnight)) {
            time.plusHours(1)
        } else {
            currentEnd
        }
        draft = draft.copy(
            startTimeText = PlanFinderLogic.formatTime24(time),
            endTimeText = PlanFinderLogic.formatTime24(adjustedEnd),
        )
        recomputeResolution()
    }

    fun onEndTimePicked(time: LocalTime) {
        draft = draft.copy(endTimeText = PlanFinderLogic.formatTime24(time))
        recomputeResolution()
    }

    fun onAllDayChange(allDay: Boolean) {
        val updated = if (allDay) {
            draft.copy(allDay = true)
        } else {
            val start = draft.startTimeText.ifBlank { "19:00" }
            val end = draft.endTimeText.ifBlank { "20:00" }
            draft.copy(allDay = false, startTimeText = start, endTimeText = end)
        }
        draft = updated
        recomputeResolution()
    }

    fun onPlaceChange(value: String) {
        draft = draft.copy(place = value)
        recomputeResolution()
    }

    fun movePastEventForward() {
        draft = PlanFinderLogic.moveToNextUpcomingDate(draft, safeNow())
        recomputeResolution()
    }

    fun clear() {
        messageText = ""
        items = emptyList()
        selectedIndex = null
        draft = CalendarEventDraft()
        resolution = null
        notice = null
    }

    override fun onCleared() {
        clear()
        super.onCleared()
    }

    private fun recomputeResolution() {
        resolution = try {
            PlanFinderLogic.resolveDraft(draft, safeNow())
        } catch (_: LinkageError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun currentDateOrDefault(): LocalDate =
        PlanFinderLogic.parseLocalDate(draft.dateText) ?: safeNow().toLocalDate()

    internal fun currentStartTimeOrDefault(): LocalTime =
        PlanFinderLogic.parseLocalTime(draft.startTimeText) ?: LocalTime.of(19, 0)

    internal fun currentEndTimeOrDefault(): LocalTime =
        PlanFinderLogic.parseLocalTime(draft.endTimeText) ?: currentStartTimeOrDefault().plusHours(1)

    private fun safeNow() = clock.now()

    private fun defaultTitleFor(category: PlanCategory?): String = when (category) {
        PlanCategory.COFFEE -> "Coffee"
        PlanCategory.DRINKS -> "Drinks"
        PlanCategory.DINNER -> "Dinner"
        PlanCategory.MOVIE -> "Movie"
        PlanCategory.WALK -> "Walk"
        PlanCategory.OTHER, null -> "Meetup"
    }

    override fun toString(): String =
        "PlanFinderViewModel(hasText=${messageText.isNotBlank()}, found=${items.size}, selected=$selectedIndex)"
}
