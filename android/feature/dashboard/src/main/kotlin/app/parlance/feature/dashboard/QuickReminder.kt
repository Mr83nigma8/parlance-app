package app.parlance.feature.dashboard

import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import javax.inject.Inject

/** Adds a reminder about a plan from another screen (issue #189). */
class QuickReminder @Inject internal constructor(private val center: ReminderCenter) {

    /**
     * Reminds him two hours before the plan at [startMillis], or closer to it when that's past. It's
     * shown only if he turned the dashboard's notifications on. The home screen shows the plan on its day,
     * and asks how it went afterward. False if nothing was added.
     *
     * @param personId who it's with, when he'd chosen them in the chat it came from.
     */
    suspend fun add(title: String, startMillis: Long, personId: String? = null): Boolean {
        if (title.isBlank()) return false
        var added = false
        val update = center.update { state, now ->
            val start = Instant.ofEpochMilli(startMillis).atZone(now.zone)
            val at = LEAD_MINUTES.map(start::minusMinutes).firstOrNull { it > now }
            if (at == null || state.reminders.size >= MAX_REMINDERS) {
                state
            } else {
                added = true
                state.copy(reminders = state.reminders + reminder(title, start, at, personId))
            }
        }
        return added && update.saved
    }

    private fun reminder(title: String, start: ZonedDateTime, at: ZonedDateTime, personId: String?): StoredReminder {
        val time = start.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
        return StoredReminder(
            id = UUID.randomUUID().toString(),
            personId = personId,
            text = formatReminderText(title, ", $time"),
            at = at.toLocalDateTime().withSecond(0).withNano(0).toString(),
            plan = StoredPlan(formatReminderText(title, ""), start.toInstant().toEpochMilli()),
        )
    }

    internal companion object {
        val LEAD_MINUTES = listOf(120L, 30L, 0L)

        /** Keeps reminder text within [MAX_REMINDER_TEXT] without negative take counts or split emoji surrogates. */
        internal fun formatReminderText(title: String, ending: String, maxChars: Int = MAX_REMINDER_TEXT): String {
            val cleanTitle = title.trim()
            val room = (maxChars - ending.length).coerceAtLeast(0)
            if (room == 0) {
                return cleanTitle.take(maxChars).dropLastWhile { it.isHighSurrogate() }
            }
            val head = cleanTitle.take(room).dropLastWhile { it.isHighSurrogate() }
            return head + ending
        }
    }
}
