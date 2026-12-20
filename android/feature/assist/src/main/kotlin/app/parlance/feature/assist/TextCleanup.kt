package app.parlance.feature.assist

import java.util.Locale

/** Tidies text read from the screen, and spots times, dates and read receipts. */
object TextCleanup {

    enum class LabelKind {
        /** Ordinary text. */
        NONE,

        /** A day or a date ("Today", "Mon, Dec 14"): a label only when it isn't in a left or right bubble. */
        DAY,

        /** A clock time or a status ("10:42 PM", "Seen", "Typing…"): always a label. */
        TIME_OR_STATUS,

        /**
         * The app's or website's own text (issue #61): typing dots, a menu label, an upgrade banner or a
         * safety notice. Always left out.
         */
        PAGE,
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

    // How long ago, as some websites write it after a date: "Dec 17, 2026 - 1 day, 22 hours."
    private const val DURATION_PART =
        "\\d+\\s?(?:s|secs?|seconds?|m|mins?|minutes?|h|hrs?|hours?|d|days?|w|wks?|weeks?|mos?|months?|y|yrs?|years?)"
    private const val DURATION = "$DURATION_PART(?:,?\\s(?:and\\s)?$DURATION_PART)*"
    private val dayAndDuration = Regex("$DAY$JOIN$DURATION(?:\\sago)?", RegexOption.IGNORE_CASE)
    private val durationAgo = Regex("$DURATION\\sago", RegexOption.IGNORE_CASE)

    /** Longer text is never treated as the page's own text. */
    private const val MAX_PAGE_TEXT_LENGTH = 240

    // Typing dots or a "more" button: only dots, ellipses, bullets and spaces.
    private val dots = Regex("[.\\u2026\\u22EF\\u2022\\u00B7\\s]+")

    // Menu and button labels that are never a whole message by themselves. Not "Home" or "More":
    // someone might answer with just that.
    private val menuLabels = setOf(
        "menu", "new", "inbox", "messages", "chats", "notifications", "settings", "search",
        "my profile", "view profile", "log out", "logout", "sign out", "upgrade", "upgrade now", "unread",
        "mark as read", "load more", "see more", "show more", "load earlier messages", "older messages",
        "back to top", "report user", "block user", "report this user", "block this user",
    )

    // Upgrade banners: "Upgrade to Lifetime! 13 days left", "Go Premium".
    private val daysLeft = Regex("\\b\\d+\\s+days?\\s+left\\b", RegexOption.IGNORE_CASE)
    private val promotion = Regex(
        "\\b(?:upgrade|premium|lifetime|trial|membership|subscription|subscribe|vip|discount|offer)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val upgradeTo = Regex(
        "^(?:upgrade|go|get|try|become|join)\\b.{0,40}\\b(?:premium|lifetime|vip|platinum|membership)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Safety notices: "We will never ask for your password", "For your safety, ...". Only "we": a person
    // writing "I'd never ask for your password" is having a conversation.
    private val neverAsk = Regex("\\bwe(?:\\s+will|'ll)?\\s+(?:never|not)\\s+ask\\b|\\bwe\\s+won't\\s+ask\\b", RegexOption.IGNORE_CASE)
    private val privateDetails = Regex(
        "\\b(?:password|credit card|bank|sensitive|payment|pin|login|social security)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val forYourSafety = Regex("^for your (?:safety|security|protection)\\b", RegexOption.IGNORE_CASE)

    /** Removes invisible formatting characters and joins all whitespace into single spaces. */
    fun normalize(raw: CharSequence): String = raw.toString().replace(invisible, "").replace(spaces, " ").trim()

    /** Whether [text] (already normalized) is a time, date, status label or the page's own text rather than a message. */
    fun labelKind(text: String): LabelKind {
        val t = text.trim()
        if (t.isEmpty()) return LabelKind.NONE
        if (isPageText(t)) return LabelKind.PAGE
        if (t.length > MAX_LABEL_LENGTH) return LabelKind.NONE
        // A website may end a time with a full stop: "Dec 17, 2026 - 1 day, 22 hours."
        val stopped = t.removeSuffix(".").trimEnd()
        return when {
            isTimeOrStatus(t) || isTimeOrStatus(stopped) -> LabelKind.TIME_OR_STATUS
            dayOnly.matches(t) || dayOnly.matches(stopped) -> LabelKind.DAY
            else -> LabelKind.NONE
        }
    }

    private fun isTimeOrStatus(t: String): Boolean =
        clockOnly.matches(t) || dayAndClock.matches(t) || status.matches(t) || activeAgo.matches(t) ||
            agoOnly.matches(t) || typing.matches(t) || dayAndDuration.matches(t) || durationAgo.matches(t)

    /**
     * True for the app's or website's own text, which read as messages on websites such as dating
     * sites (issue #61): typing dots, menu labels, upgrade banners and safety notices. Only patterns
     * that a person rarely writes as a whole message.
     */
    private fun isPageText(t: String): Boolean {
        if (t.length > MAX_PAGE_TEXT_LENGTH) return false
        if (dots.matches(t)) {
            val marks = t.count { it == '.' || it == '\u2022' || it == '\u00B7' }
            if (marks >= 2 || t.any { it == '\u2026' || it == '\u22EF' }) return true
        }
        if (t.lowercase(Locale.ROOT).trimEnd('.', '!', ':', ' ') in menuLabels) return true
        if (daysLeft.containsMatchIn(t) && promotion.containsMatchIn(t)) return true
        if (upgradeTo.containsMatchIn(t)) return true
        if (neverAsk.containsMatchIn(t) && privateDetails.containsMatchIn(t)) return true
        return forYourSafety.containsMatchIn(t)
    }
}
