package app.parlance.feature.planfinder

import android.content.Intent
import android.provider.CalendarContract
import app.parlance.core.timeparse.PlanCategory
import app.parlance.core.timeparse.TimeMention
import app.parlance.core.timeparse.TimeParser
import app.parlance.core.timeparse.TimePrecision
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.Year
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** One candidate date when an ambiguous phrase (such as `3/4` or `next Friday`) could mean two dates. */
internal data class DateChoice(
    val date: LocalDate,
    val labelKind: DateChoiceKind,
) {
    override fun toString(): String = "DateChoice(date=$date, kind=$labelKind)"
}

internal enum class DateChoiceKind {
    MONTH_DAY,
    DAY_MONTH,
    THIS_WEEK,
    NEXT_WEEK,
}

/** One detected time expression paired with optional [PlanCategory] and ambiguous date choices. */
internal data class DetectedPlanItem(
    val index: Int,
    val mention: TimeMention,
    val matchedPhrase: String,
    val category: PlanCategory?,
    val dateChoices: List<DateChoice>,
) {
    override fun toString(): String =
        "DetectedPlanItem(index=$index, precision=${mention.precision}, choices=${dateChoices.size})"
}

/** Notice shown when the chosen local date/time hits a daylight saving transition. */
internal enum class DstNotice {
    SPRING_FORWARD_GAP,
    FALL_BACK_OVERLAP,
}

/** Editable calendar event draft kept strictly in memory. Never leaks title/place in [toString]. */
internal data class CalendarEventDraft(
    val title: String = "",
    val dateText: String = "",
    val startTimeText: String = "",
    val endTimeText: String = "",
    val allDay: Boolean = false,
    val place: String = "",
) {
    override fun toString(): String = "CalendarEventDraft(allDay=$allDay, hasTitle=${title.isNotBlank()})"
}

/** Validated calendar event ready to hand to Android's calendar insert intent. */
internal data class ResolvedCalendarEvent(
    val title: String,
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val allDay: Boolean,
    val place: String,
    val isInPast: Boolean,
    val dstNotice: DstNotice?,
) {
    override fun toString(): String =
        "ResolvedCalendarEvent(allDay=$allDay, inPast=$isInPast, dst=$dstNotice)"
}

internal enum class DraftValidationError {
    MISSING_TITLE,
    INVALID_DATE,
    INVALID_START_TIME,
    INVALID_END_TIME,
    END_BEFORE_START,
}

internal sealed interface DraftResolution {
    data class Valid(val event: ResolvedCalendarEvent) : DraftResolution {
        override fun toString(): String = "DraftResolution.Valid($event)"
    }

    data class Invalid(val error: DraftValidationError) : DraftResolution {
        override fun toString(): String = "DraftResolution.Invalid($error)"
    }
}

/**
 * Pure parsing, two-date ambiguity detection, DST-aware resolution, past-time detection, and
 * Android `CalendarContract` insert intent builder for `:feature:planfinder`.
 */
internal object PlanFinderLogic {

    private val numericSlashRegex = Regex("""(?<![\d/\-])(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?(?![\d/\-])""")
    private val nextWeekdayRegex = Regex(
        """\bnext\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues|tue|wed|thurs|thur|thu|fri|sat|sun)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val dowMap = mapOf(
        "mon" to DayOfWeek.MONDAY, "monday" to DayOfWeek.MONDAY,
        "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY, "tuesday" to DayOfWeek.TUESDAY,
        "wed" to DayOfWeek.WEDNESDAY, "wednesday" to DayOfWeek.WEDNESDAY,
        "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "thursday" to DayOfWeek.THURSDAY,
        "fri" to DayOfWeek.FRIDAY, "friday" to DayOfWeek.FRIDAY,
        "sat" to DayOfWeek.SATURDAY, "saturday" to DayOfWeek.SATURDAY,
        "sun" to DayOfWeek.SUNDAY, "sunday" to DayOfWeek.SUNDAY,
    )

    private val timeFormatters: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("H:mm", Locale.US),
        DateTimeFormatter.ofPattern("HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("h:mm a", Locale.US),
        DateTimeFormatter.ofPattern("h:mma", Locale.US),
        DateTimeFormatter.ofPattern("h a", Locale.US),
        DateTimeFormatter.ofPattern("ha", Locale.US),
    )

    fun analyze(text: String, now: ZonedDateTime): List<DetectedPlanItem> {
        if (text.isBlank()) return emptyList()
        val parsed = TimeParser.parse(text, now)
        val plansBySpan = parsed.plans.associateBy { it.mention.span }
        return parsed.mentions.mapIndexed { index, mention ->
            val start = mention.span.start.coerceIn(0, text.length)
            val end = mention.span.endExclusive.coerceIn(start, text.length)
            val phrase = text.substring(start, end)
            val plan = plansBySpan[mention.span]
            DetectedPlanItem(
                index = index,
                mention = mention,
                matchedPhrase = phrase,
                category = plan?.category,
                dateChoices = ambiguousDateChoices(phrase, mention.start.toLocalDate(), now.toLocalDate()),
            )
        }
    }

    /**
     * Detects when a matched phrase could reasonably mean two different calendar dates:
     * 1. Slash dates like `3/4` where both numbers are `1..12` and differ (`M/D` vs `D/M`).
     * 2. `"next <Weekday>"` when the same weekday also falls later in the current week.
     */
    fun ambiguousDateChoices(
        phrase: String,
        resolvedDate: LocalDate,
        refDate: LocalDate,
    ): List<DateChoice> {
        numericSlashRegex.find(phrase)?.let { match ->
            val first = match.groupValues[1].toIntOrNull()
            val second = match.groupValues[2].toIntOrNull()
            val explicitYear = match.groupValues[3].toIntOrNull()?.let { if (it < 100) 2000 + it else it }
            if (first != null && second != null && first in 1..12 && second in 1..12 && first != second) {
                val monthDay = resolveMonthDay(Month.of(first), second, explicitYear, refDate)
                val dayMonth = resolveMonthDay(Month.of(second), first, explicitYear, refDate)
                if (monthDay != null && dayMonth != null && monthDay != dayMonth) {
                    return listOf(
                        DateChoice(monthDay, DateChoiceKind.MONTH_DAY),
                        DateChoice(dayMonth, DateChoiceKind.DAY_MONTH),
                    )
                }
            }
        }

        nextWeekdayRegex.find(phrase)?.let { match ->
            val dow = dowMap[match.groupValues[1].lowercase(Locale.ROOT)]
            if (dow != null) {
                val comingDaysAhead = (dow.value - refDate.dayOfWeek.value + 7) % 7
                val thisWeekDate = refDate.plusDays(comingDaysAhead.toLong())
                val nextMonday = refDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1)
                val nextWeekDate = nextMonday.plusDays((dow.value - 1).toLong())
                if (thisWeekDate != nextWeekDate && !thisWeekDate.isBefore(refDate)) {
                    return listOf(
                        DateChoice(thisWeekDate, DateChoiceKind.THIS_WEEK),
                        DateChoice(nextWeekDate, DateChoiceKind.NEXT_WEEK),
                    )
                }
            }
        }

        return emptyList()
    }

    fun draftFromItem(item: DetectedPlanItem, defaultTitle: String): CalendarEventDraft {
        val mention = item.mention
        val isAllDay = mention.precision == TimePrecision.DAY
        val startLocal = mention.start.toLocalTime()
        val endZoned = if (!isAllDay && !mention.end.isAfter(mention.start)) {
            mention.start.plusHours(1)
        } else {
            mention.end
        }
        return CalendarEventDraft(
            title = defaultTitle,
            dateText = mention.start.toLocalDate().toString(),
            startTimeText = if (isAllDay) "" else formatTime24(startLocal),
            endTimeText = if (isAllDay) "" else formatTime24(endZoned.toLocalTime()),
            allDay = isAllDay,
            place = "",
        )
    }

    fun resolveDraft(
        draft: CalendarEventDraft,
        now: ZonedDateTime,
        zone: ZoneId = now.zone,
    ): DraftResolution {
        val cleanTitle = draft.title.trim()
        if (cleanTitle.isEmpty()) return DraftResolution.Invalid(DraftValidationError.MISSING_TITLE)

        val date = parseLocalDate(draft.dateText)
            ?: return DraftResolution.Invalid(DraftValidationError.INVALID_DATE)

        if (draft.allDay) {
            val start = date.atStartOfDay(zone)
            val end = date.plusDays(1).atStartOfDay(zone)
            val inPast = date.isBefore(now.toLocalDate())
            return DraftResolution.Valid(
                ResolvedCalendarEvent(
                    title = cleanTitle,
                    start = start,
                    end = end,
                    allDay = true,
                    place = draft.place.trim(),
                    isInPast = inPast,
                    dstNotice = null,
                ),
            )
        }

        val startLocal = parseLocalTime(draft.startTimeText)
            ?: return DraftResolution.Invalid(DraftValidationError.INVALID_START_TIME)
        val endLocal = parseLocalTime(draft.endTimeText)
            ?: return DraftResolution.Invalid(DraftValidationError.INVALID_END_TIME)

        val startLdt = LocalDateTime.of(date, startLocal)
        val startZoned = ZonedDateTime.of(startLdt, zone)
        val dstNotice = detectDstNotice(startLdt, startZoned, zone)

        var endDate = date
        if (endLocal.isBefore(startLocal) || endLocal == startLocal) {
            // Allow short evening plans crossing midnight (e.g. 23:00 to 00:30), otherwise error.
            if (startLocal.hour >= 20 && endLocal.hour <= 5) {
                endDate = date.plusDays(1)
            } else {
                return DraftResolution.Invalid(DraftValidationError.END_BEFORE_START)
            }
        }
        var endZoned = ZonedDateTime.of(LocalDateTime.of(endDate, endLocal), zone)
        if (!endZoned.isAfter(startZoned)) {
            // Spring-forward gap could collapse a wall-clock span; guarantee positive duration.
            endZoned = startZoned.plusHours(1)
        }

        val inPast = startZoned.isBefore(now)
        return DraftResolution.Valid(
            ResolvedCalendarEvent(
                title = cleanTitle,
                start = startZoned,
                end = endZoned,
                allDay = false,
                place = draft.place.trim(),
                isInPast = inPast,
                dstNotice = dstNotice,
            ),
        )
    }

    /** Moves a past draft date forward to the next upcoming date cleanly. */
    fun moveToNextUpcomingDate(draft: CalendarEventDraft, now: ZonedDateTime): CalendarEventDraft {
        val current = parseLocalDate(draft.dateText) ?: now.toLocalDate()
        val today = now.toLocalDate()
        val nextDate = when {
            current.isEqual(today) -> today.plusDays(1)
            current.isBefore(today) -> today.plusDays(1)
            else -> current
        }
        return draft.copy(dateText = nextDate.toString())
    }

    /**
     * Builds Android's standard calendar insert intent. Needs no calendar permissions and never
     * writes to any calendar without the owner confirming in their own calendar app.
     *
     * Android's `CalendarContract` requires all-day events to use UTC midnight boundaries and
     * `EVENT_TIMEZONE = "UTC"` so the event lands on the exact calendar date in every time zone.
     */
    fun buildCalendarInsertIntent(event: ResolvedCalendarEvent): Intent =
        Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            if (event.allDay) {
                val localDate = event.start.toLocalDate()
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, allDayUtcStartMillis(localDate))
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, allDayUtcEndMillis(localDate))
                putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                putExtra(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
            } else {
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.start.toInstant().toEpochMilli())
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end.toInstant().toEpochMilli())
                putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
                putExtra(CalendarContract.Events.EVENT_TIMEZONE, event.start.zone.id)
            }
            putExtra(CalendarContract.Events.TITLE, event.title)
            if (event.place.isNotEmpty()) {
                putExtra(CalendarContract.Events.EVENT_LOCATION, event.place)
            }
        }

    /** Exact UTC midnight epoch millis for an Android all-day event's start date. */
    fun allDayUtcStartMillis(date: LocalDate): Long =
        date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /** Exact UTC midnight epoch millis for an Android all-day event's exclusive end date. */
    fun allDayUtcEndMillis(date: LocalDate): Long =
        date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /** Converts a Material 3 UTC-midnight DatePicker selection back to a [LocalDate]. */
    fun utcPickerMillisToLocalDate(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

    /** Local-zone start instant passed to `onAddReminder(title, startMillis)`. */
    fun reminderStartMillis(event: ResolvedCalendarEvent): Long =
        event.start.toInstant().toEpochMilli()

    fun parseLocalDate(raw: String): LocalDate? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            LocalDate.parse(trimmed)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun parseLocalTime(raw: String): LocalTime? {
        val trimmed = raw.trim().uppercase(Locale.US).replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty()) return null
        for (formatter in timeFormatters) {
            try {
                return LocalTime.parse(trimmed, formatter)
            } catch (_: DateTimeParseException) {
                // Try next format.
            }
        }
        return null
    }

    fun formatTime24(time: LocalTime): String =
        String.format(Locale.US, "%02d:%02d", time.hour, time.minute)

    private fun detectDstNotice(
        requested: LocalDateTime,
        resolved: ZonedDateTime,
        zone: ZoneId,
    ): DstNotice? {
        if (resolved.toLocalDateTime() != requested) {
            return DstNotice.SPRING_FORWARD_GAP
        }
        val validOffsets = zone.rules.getValidOffsets(requested)
        if (validOffsets.size > 1) {
            return DstNotice.FALL_BACK_OVERLAP
        }
        return null
    }

    private fun resolveMonthDay(month: Month, day: Int, explicitYear: Int?, refDate: LocalDate): LocalDate? {
        if (explicitYear != null) {
            return runCatching { LocalDate.of(explicitYear, month, day) }.getOrNull()
        }
        val thisYear = tryLocalDate(refDate.year, month, day)
        if (thisYear != null && !thisYear.isBefore(refDate)) return thisYear
        for (offset in 1..4) {
            val next = tryLocalDate(refDate.year + offset, month, day)
            if (next != null && !next.isBefore(refDate)) return next
        }
        return null
    }

    private fun tryLocalDate(year: Int, month: Month, day: Int): LocalDate? {
        val maxDay = month.length(Year.isLeap(year.toLong()))
        return if (day in 1..maxDay) LocalDate.of(year, month, day) else null
    }
}
