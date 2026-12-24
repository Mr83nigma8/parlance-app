package app.parlance.feature.dashboard

import java.time.LocalDate
import java.time.MonthDay

/** A date found in a detail's text. [toString] leaves it out. */
internal data class WrittenDate(val monthDay: MonthDay, val year: Int?) {
    /** The date itself, or without a year the first such day on or after [from]. */
    fun onOrAfter(from: LocalDate): LocalDate {
        if (year != null) return monthDay.atYear(year)
        val thisYear = monthDay.atYear(from.year)
        return if (thisYear < from) monthDay.atYear(from.year + 1) else thisYear
    }

    override fun toString(): String = "WrittenDate"
}

/**
 * Reads the dates the owner typed as text in X Vault, such as "March 3" or "June 5, 2027". It never
 * guesses: 3/4 could be March 4 or April 3, and text with two dates could mean either, so both read
 * as unclear (null).
 */
internal object WrittenDates {
    private const val MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|" +
        "sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?"
    private const val DAY = "(\\d{1,2})(?:st|nd|rd|th)?"
    private const val YEAR = "(?:,?\\s+(\\d{4}))?"
    private val monthFirst = Regex("\\b$MONTH\\s+$DAY\\b$YEAR\\b", RegexOption.IGNORE_CASE)
    private val dayFirst = Regex("\\b$DAY\\s+(?:of\\s+)?$MONTH(?![a-z])$YEAR\\b", RegexOption.IGNORE_CASE)
    private val iso = Regex("(?<![\\d-])(\\d{4})-(\\d{2})-(\\d{2})(?![\\d-])")
    private val numeric = Regex("(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](?:\\d{4}|\\d{2}))?")
    private val monthKeys = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** A birthday's month and day, or null when the text doesn't say clearly. */
    fun birthday(text: String): MonthDay? {
        val named = named(text)
        if (named.isNotEmpty()) return named.map { it.monthDay }.distinct().singleOrNull()
        val (first, second) = numeric.matchEntire(text.trim())?.destructured?.let { (a, b) -> a.toInt() to b.toInt() } ?: return null
        val readings = setOfNotNull(monthDay(first, second), monthDay(second, first))
        return readings.singleOrNull()
    }

    /** The one date an event's text names with a month's name or as 2027-06-05, or null. */
    fun event(text: String): WrittenDate? = named(text).distinct().singleOrNull()

    private fun named(text: String): List<WrittenDate> =
        monthFirst.findAll(text).mapNotNull { date(month(it.groupValues[1]), it.groupValues[2], it.groupValues[3]) }.toList() +
            dayFirst.findAll(text).mapNotNull { date(month(it.groupValues[2]), it.groupValues[1], it.groupValues[3]) } +
            iso.findAll(text).mapNotNull { date(it.groupValues[2].toInt(), it.groupValues[3], it.groupValues[1]) }

    private fun month(name: String): Int = monthKeys.indexOf(name.take(3).lowercase()) + 1

    private fun date(month: Int, day: String, year: String): WrittenDate? =
        monthDay(month, day.toInt())?.let { WrittenDate(it, year.toIntOrNull()) }

    private fun monthDay(month: Int, day: Int): MonthDay? = runCatching { MonthDay.of(month, day) }.getOrNull()
}
