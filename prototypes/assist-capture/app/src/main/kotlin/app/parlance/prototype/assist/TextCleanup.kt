package app.parlance.prototype.assist

/** Tidies text read from the screen, and spots times, dates and read receipts. */
object TextCleanup {

    enum class LabelKind {
        /** Ordinary text. */
        NONE,

        /** A day or a date ("Today", "Mon, Dec 14"): a label only when it isn't in a left or right bubble. */
        DAY,

        /** A clock time or a status ("10:42 PM", "Seen", "Typing…"): always a label. */
        TIME_OR_STATUS,
    }

    /** Longer text is never treated as a label. */
    private const val MAX_LABEL_LENGTH = 48

    private const val CLOCK = "\\d{1,2}[:.]\\d{2}(?:\\s?[ap]\\.?\\s?m\\.?)?"
    private const val WEEKDAY =
        "(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues|tue|wed|thurs|thur|thu|fri|sat|sun)\\.?"
    private const val MONTH =
        "(?:january|february|march|april|may|june|july|august|september|october|november|december" +
            "|jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec)\\.?"
    private const val DAY_OF_MONTH = "\\d{1,2}(?:st|nd|rd|th)?"
    private const val CALENDAR_DATE =
        "(?:$WEEKDAY,?\\s)?(?:$MONTH\\s$DAY_OF_MONTH|$DAY_OF_MONTH\\s$MONTH)(?:,?\\s\\d{4})?"
    private const val NUMERIC_DATE = "\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{1,4}"
    private const val DAY = "(?:today|yesterday|$WEEKDAY|$CALENDAR_DATE|$NUMERIC_DATE)"

    // Between a day and a time: a space, or a comma, bullet, middle dot, bar or dash; then maybe "at".
    private const val JOIN = "(?:\\s?[,\\u2022\\u00B7|-]\\s?|\\s)(?:at\\s)?"
    private const val AGO =
        "(?:just now|\\d+\\s?(?:s|sec|secs|seconds?|m|min|mins|minutes?|h|hr|hrs|hours?|d|days?|w|wk|wks|weeks?)\\sago)"
    private const val ELLIPSIS = "(?:\\u2026|\\.{3})?"
    private const val STATUS =
        "(?:seen|read|delivered|sent|sending|edited|typing|online|active now|not delivered|not sent|failed to send|tap to retry)"

    // Invisible formatting characters that apps wrap around names and times. Zero-width
    // joiners (U+200C, U+200D) are kept: emoji and some scripts need them.
    private val invisible = Regex("[\\u00AD\\u200B\\u200E\\u200F\\u202A-\\u202E\\u2060\\u2066-\\u2069\\uFEFF]")
    private val spaces = Regex("[\\s\\u00A0\\u2007\\u202F\\u3000]+")

    private val clockOnly = Regex(CLOCK, RegexOption.IGNORE_CASE)
    private val dayOnly = Regex(DAY, RegexOption.IGNORE_CASE)
    private val dayAndClock = Regex("$DAY$JOIN$CLOCK", RegexOption.IGNORE_CASE)
    private val status = Regex("$STATUS$ELLIPSIS(?:$JOIN(?:$CLOCK|$AGO|$DAY(?:$JOIN$CLOCK)?))?", RegexOption.IGNORE_CASE)
    private val activeAgo = Regex("active\\s(?:$AGO|today|yesterday)", RegexOption.IGNORE_CASE)
    private val agoOnly = Regex(AGO, RegexOption.IGNORE_CASE)
    private val typing = Regex("(?:\\S+\\s){1,3}(?:is|are) typing$ELLIPSIS", RegexOption.IGNORE_CASE)

    /** Removes invisible formatting characters and joins all whitespace into single spaces. */
    fun normalize(raw: CharSequence): String = raw.toString().replace(invisible, "").replace(spaces, " ").trim()

    /** Whether [text] (already normalized) is a time, date or status label rather than a message. */
    fun labelKind(text: String): LabelKind {
        val t = text.trim()
        if (t.isEmpty() || t.length > MAX_LABEL_LENGTH) return LabelKind.NONE
        return when {
            clockOnly.matches(t) || dayAndClock.matches(t) || status.matches(t) ||
                activeAgo.matches(t) || agoOnly.matches(t) || typing.matches(t) -> LabelKind.TIME_OR_STATUS
            dayOnly.matches(t) -> LabelKind.DAY
            else -> LabelKind.NONE
        }
    }
}
