package app.parlance.core.timeparse

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.Year
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Finds absolute, fuzzy and relative English time mentions in chat text relative to a reference
 * [ZonedDateTime], and pairs them with meetup plan detection.
 *
 * ### "this <Weekday>" versus "next <Weekday>" rule
 * Weeks run Monday through Sunday.
 * - Bare `"Friday"` or `"this Friday"` resolves to the nearest occurrence of Friday on or after
 *   the reference date (0..6 days ahead). If it is already Friday and an attached clock time or
 *   part-of-day has already passed, it advances 7 days so a future plan is never in the past.
 * - `"next Friday"` resolves to Friday of the **following** Monday–Sunday week (i.e. next Monday
 *   plus the weekday offset). For example, on Wednesday Dec 9, `"this Friday"` is Dec 11 and
 *   `"next Friday"` is Dec 18; on Friday Dec 11, `"this Friday"` is Dec 11 (or Dec 18 if the
 *   attached time has passed) and `"next Friday"` is Dec 18.
 *
 * ### Evening default and DST safety
 * - Social clock times without AM/PM (such as `"at 8"`, `"7:30"`, `"730"`, `"8ish"`) default to
 *   evening/PM (hours 1..11 become 13..23) unless paired with an explicit morning window.
 * - Calendar dates and wall times resolve through [ZonedDateTime.of], which handles DST gaps and
 *   overlaps cleanly; elapsed relative offsets (`"in 2 hours"`, `"in 30 minutes"`) add exact
 *   elapsed duration on [ZonedDateTime].
 */
object TimeParser {

    fun parse(text: String, reference: ZonedDateTime): TimeParseResult {
        val mentions = findMentions(text, reference)
        val plans = PlanDetector.detect(text, mentions)
        return TimeParseResult(mentions = mentions, plans = plans)
    }

    fun findMentions(text: String, reference: ZonedDateTime): List<TimeMention> {
        if (text.isBlank()) return emptyList()

        val tokens = collectRawTokens(text, reference)
        if (tokens.isEmpty()) return emptyList()

        val merged = mergeAdjacentTokens(text, tokens, reference)
        return merged.map { resolveToken(it, reference) }
    }

    // ---- Internal token representation before resolution ----

    private enum class TokenKind { DATE, PART_OF_DAY, CLOCK_TIME, RELATIVE }

    private enum class PartOfDay(val startHour: Int, val startMin: Int, val endHour: Int, val endMin: Int, val isMorning: Boolean = false) {
        MORNING(8, 0, 12, 0, isMorning = true),
        LUNCH(11, 30, 14, 0),
        AFTERNOON(12, 0, 17, 0),
        AFTER_WORK(17, 0, 20, 0),
        EVENING(18, 0, 23, 0),
        DINNER(18, 0, 21, 0),
        NIGHT(20, 0, 23, 59),
    }

    private data class ClockSpec(
        val hour: Int,
        val minute: Int,
        val explicitMeridiem: Boolean,
        val is24Hour: Boolean,
        val isFuzzy: Boolean,
        val precision: TimePrecision,
    )

    private data class RawToken(
        val span: TextSpan,
        val kind: TokenKind,
        val date: LocalDate? = null,
        val endDateExclusive: LocalDate? = null,
        val partOfDay: PartOfDay? = null,
        val clock: ClockSpec? = null,
        val resolvedStart: ZonedDateTime? = null,
        val resolvedEnd: ZonedDateTime? = null,
        val relativePrecision: TimePrecision? = null,
        val confidence: Double = 0.9,
        val canRollWeekIfPast: Boolean = false,
        val canRollDayIfPast: Boolean = false,
    )

    // ---- Regex patterns ----

    private val MONTH_MAP = mapOf(
        "jan" to Month.JANUARY, "january" to Month.JANUARY,
        "feb" to Month.FEBRUARY, "february" to Month.FEBRUARY,
        "mar" to Month.MARCH, "march" to Month.MARCH,
        "apr" to Month.APRIL, "april" to Month.APRIL,
        "may" to Month.MAY,
        "jun" to Month.JUNE, "june" to Month.JUNE,
        "jul" to Month.JULY, "july" to Month.JULY,
        "aug" to Month.AUGUST, "august" to Month.AUGUST,
        "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER, "september" to Month.SEPTEMBER,
        "oct" to Month.OCTOBER, "october" to Month.OCTOBER,
        "nov" to Month.NOVEMBER, "november" to Month.NOVEMBER,
        "dec" to Month.DECEMBER, "december" to Month.DECEMBER,
    )

    private val DOW_MAP = mapOf(
        "mon" to DayOfWeek.MONDAY, "monday" to DayOfWeek.MONDAY,
        "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY, "tuesday" to DayOfWeek.TUESDAY,
        "wed" to DayOfWeek.WEDNESDAY, "wednesday" to DayOfWeek.WEDNESDAY,
        "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "thursday" to DayOfWeek.THURSDAY,
        "fri" to DayOfWeek.FRIDAY, "friday" to DayOfWeek.FRIDAY,
        "sat" to DayOfWeek.SATURDAY, "saturday" to DayOfWeek.SATURDAY,
        "sun" to DayOfWeek.SUNDAY, "sunday" to DayOfWeek.SUNDAY,
    )

    private val RELATIVE_HOURS_REGEX = Regex(
        "\\bin\\s+(?:an|a|half\\s+an|(\\d{1,2}))\\s+(hours?|hrs?|minutes?|mins?)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val RELATIVE_DAYS_REGEX = Regex(
        "\\bin\\s+(?:(a\\s+few|a\\s+couple(?:\\s+of)?|a|an|\\d{1,2})\\s+(days?|weeks?))\\b",
        RegexOption.IGNORE_CASE,
    )
    private val NEXT_WEEK_REGEX = Regex("\\bnext\\s+week\\b", RegexOption.IGNORE_CASE)

    private val MONTH_DAY_REGEX = Regex(
        "\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s*(\\d{4}))?\\b",
        RegexOption.IGNORE_CASE,
    )
    private val NUMERIC_DATE_REGEX = Regex(
        "(?<![\\d/\\-])(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?(?![\\d/\\-])",
    )
    private val ORDINAL_DAY_REGEX = Regex(
        "\\bthe\\s+(\\d{1,2})(?:st|nd|rd|th)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val WEEKEND_REGEX = Regex("\\b(this|next|the)\\s+weekend\\b", RegexOption.IGNORE_CASE)
    private val SPECIAL_DAY_REGEX = Regex("\\b(tonight|2nite|today|tomorrow|tmrw|tmr|2moro)\\b", RegexOption.IGNORE_CASE)
    private val WEEKDAY_REGEX = Regex(
        "\\b(?:(this|next)\\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues|tue|wed|thurs|thur|thu|fri|sat|sun)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val PART_OF_DAY_REGEX = Regex(
        "\\b(after\\s+work|lunchtime|lunch|dinnertime|dinner|morning|afternoon|evening|night)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val NOON_MIDNIGHT_REGEX = Regex("\\b(noonish|noon|midnight)\\b", RegexOption.IGNORE_CASE)
    private val CLOCK_COLON_REGEX = Regex(
        "(?<!\\d)(\\d{1,2}):(\\d{2})\\s*(am|pm)?(ish)?\\b",
        RegexOption.IGNORE_CASE,
    )
    private val CLOCK_MERIDIEM_OR_ISH_REGEX = Regex(
        "(?<!\\d)(\\d{1,2})(?:\\s*(am|pm)(ish)?|ish)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val CLOCK_COMPACT_REGEX = Regex(
        "\\b(?:(?:at|around|by|@)\\s+)?(\\d{3,4})\\s*(am|pm)?(ish)?\\b",
        RegexOption.IGNORE_CASE,
    )
    private val CLOCK_BARE_AT_REGEX = Regex(
        "\\b(?:at|around|@)\\s+(\\d{1,2})(?!\\s*[:/\\d])\\b",
        RegexOption.IGNORE_CASE,
    )

    private val CONNECTOR_REGEX = Regex("^\\s*(?:,|at|around|by|@|on|for|in\\s+the)?\\s*$", RegexOption.IGNORE_CASE)

    private fun collectRawTokens(text: String, ref: ZonedDateTime): List<RawToken> {
        val found = mutableListOf<RawToken>()
        val refDate = ref.toLocalDate()
        val zone = ref.zone

        fun overlapsExisting(span: TextSpan): Boolean =
            found.any { it.span.start < span.endExclusive && span.start < it.span.endExclusive }

        fun addIfFree(token: RawToken) {
            if (!overlapsExisting(token.span)) found.add(token)
        }

        // 1. Relative elapsed hours / minutes
        for (m in RELATIVE_HOURS_REGEX.findAll(text)) {
            val raw = m.value.lowercase()
            val num = m.groupValues[1].toLongOrNull()
            val unit = m.groupValues[2].lowercase()
            val (start, precision) = when {
                raw.contains("half") -> ref.plusMinutes(30) to TimePrecision.MINUTE
                unit.startsWith("min") -> ref.plusMinutes(num ?: 1L) to TimePrecision.MINUTE
                else -> ref.plusHours(num ?: 1L) to TimePrecision.HOUR
            }
            val end = if (precision == TimePrecision.HOUR) start.plusHours(1) else start
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.RELATIVE,
                    resolvedStart = start,
                    resolvedEnd = end,
                    relativePrecision = precision,
                    confidence = 0.92,
                ),
            )
        }

        // 2. Relative days / weeks
        for (m in RELATIVE_DAYS_REGEX.findAll(text)) {
            val qty = m.groupValues[1].lowercase().replace(Regex("\\s+"), " ")
            val unit = m.groupValues[2].lowercase()
            val isWeek = unit.startsWith("week")
            val (days, conf) = when {
                qty == "a few" -> (if (isWeek) 21L else 3L) to 0.65
                qty.startsWith("a couple") -> (if (isWeek) 14L else 2L) to 0.72
                qty == "a" || qty == "an" -> (if (isWeek) 7L else 1L) to 0.90
                else -> {
                    val n = qty.toLongOrNull() ?: continue
                    (if (isWeek) n * 7L else n) to 0.92
                }
            }
            val targetDate = refDate.plusDays(days)
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.DATE,
                    date = targetDate,
                    confidence = conf,
                ),
            )
        }

        for (m in NEXT_WEEK_REGEX.findAll(text)) {
            val nextMonday = refDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1)
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.DATE,
                    date = nextMonday,
                    endDateExclusive = nextMonday.plusWeeks(1),
                    confidence = 0.70,
                ),
            )
        }

        // 3. Explicit month + day ("Dec 24", "Jan 2")
        for (m in MONTH_DAY_REGEX.findAll(text)) {
            val month = MONTH_MAP[m.groupValues[1].lowercase()] ?: continue
            val day = m.groupValues[2].toIntOrNull() ?: continue
            val explicitYear = m.groupValues[3].toIntOrNull()
            val resolved = resolveMonthDay(month, day, explicitYear, refDate) ?: continue
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.DATE,
                    date = resolved,
                    confidence = 0.95,
                ),
            )
        }

        // 4. Numeric dates ("12/24", "1/2")
        for (m in NUMERIC_DATE_REGEX.findAll(text)) {
            val monthNum = m.groupValues[1].toIntOrNull() ?: continue
            val day = m.groupValues[2].toIntOrNull() ?: continue
            if (monthNum !in 1..12 || day !in 1..31) continue
            val rawYear = m.groupValues[3].toIntOrNull()
            val explicitYear = rawYear?.let { if (it < 100) 2000 + it else it }
            val resolved = resolveMonthDay(Month.of(monthNum), day, explicitYear, refDate) ?: continue
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.DATE,
                    date = resolved,
                    confidence = 0.92,
                ),
            )
        }

        // 5. Ordinal day ("the 24th")
        for (m in ORDINAL_DAY_REGEX.findAll(text)) {
            val day = m.groupValues[1].toIntOrNull() ?: continue
            if (day !in 1..31) continue
            val resolved = resolveOrdinalDay(day, refDate) ?: continue
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.DATE,
                    date = resolved,
                    confidence = 0.85,
                ),
            )
        }

        // 6. Weekends ("this weekend", "next weekend")
        for (m in WEEKEND_REGEX.findAll(text)) {
            val mod = m.groupValues[1].lowercase()
            val thisMonday = refDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val thisSat = thisMonday.plusDays(5)
            val (startDate, endExcl) = when (mod) {
                "next" -> thisSat.plusWeeks(1) to thisSat.plusWeeks(1).plusDays(2)
                else -> {
                    if (refDate.dayOfWeek == DayOfWeek.SUNDAY) {
                        refDate to refDate.plusDays(1)
                    } else {
                        thisSat to thisSat.plusDays(2)
                    }
                }
            }
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.DATE,
                    date = startDate,
                    endDateExclusive = endExcl,
                    confidence = 0.88,
                ),
            )
        }

        // 7. Special relative days ("tonight", "2nite", "today", "tomorrow", "tmrw")
        for (m in SPECIAL_DAY_REGEX.findAll(text)) {
            when (val word = m.groupValues[1].lowercase()) {
                "tonight", "2nite" -> addIfFree(
                    RawToken(
                        span = TextSpan(m.range.first, m.range.last + 1),
                        kind = TokenKind.DATE,
                        date = refDate,
                        partOfDay = PartOfDay.EVENING,
                        confidence = 0.92,
                    ),
                )
                "today" -> addIfFree(
                    RawToken(
                        span = TextSpan(m.range.first, m.range.last + 1),
                        kind = TokenKind.DATE,
                        date = refDate,
                        confidence = 0.92,
                    ),
                )
                "tomorrow", "tmrw", "tmr", "2moro" -> addIfFree(
                    RawToken(
                        span = TextSpan(m.range.first, m.range.last + 1),
                        kind = TokenKind.DATE,
                        date = refDate.plusDays(1),
                        confidence = 0.94,
                    ),
                )
                else -> Unit
            }
        }

        // 8. Weekdays ("Friday", "this Friday", "next Friday")
        for (m in WEEKDAY_REGEX.findAll(text)) {
            val mod = m.groupValues[1].lowercase()
            val dow = DOW_MAP[m.groupValues[2].lowercase()] ?: continue
            val targetDate = resolveWeekday(dow, mod, refDate)
            val canRoll = mod != "next" && targetDate == refDate
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.DATE,
                    date = targetDate,
                    confidence = 0.92,
                    canRollWeekIfPast = canRoll,
                ),
            )
        }

        // 9. Noon / midnight
        for (m in NOON_MIDNIGHT_REGEX.findAll(text)) {
            val word = m.groupValues[1].lowercase()
            val clock = when (word) {
                "noonish" -> ClockSpec(12, 0, explicitMeridiem = true, is24Hour = false, isFuzzy = true, precision = TimePrecision.HOUR)
                "noon" -> ClockSpec(12, 0, explicitMeridiem = true, is24Hour = false, isFuzzy = false, precision = TimePrecision.HOUR)
                else -> ClockSpec(0, 0, explicitMeridiem = true, is24Hour = true, isFuzzy = false, precision = TimePrecision.HOUR)
            }
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.CLOCK_TIME,
                    clock = clock,
                    confidence = if (clock.isFuzzy) 0.78 else 0.92,
                    canRollDayIfPast = true,
                ),
            )
        }

        // 10. Clock times with colon ("7:30", "19:00", "7:30pm")
        for (m in CLOCK_COLON_REGEX.findAll(text)) {
            val rawHour = m.groupValues[1].toIntOrNull() ?: continue
            val minute = m.groupValues[2].toIntOrNull() ?: continue
            val meridiem = m.groupValues[3].lowercase()
            val fuzzy = m.groupValues[4].isNotEmpty()
            if (minute !in 0..59) continue
            val clock = buildClockSpec(rawHour, minute, meridiem, fuzzy, TimePrecision.MINUTE) ?: continue
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.CLOCK_TIME,
                    clock = clock,
                    confidence = if (fuzzy) 0.80 else 0.95,
                    canRollDayIfPast = true,
                ),
            )
        }

        // 11. Clock times with am/pm or -ish ("7pm", "8ish", "7pmish")
        for (m in CLOCK_MERIDIEM_OR_ISH_REGEX.findAll(text)) {
            val rawHour = m.groupValues[1].toIntOrNull() ?: continue
            val meridiem = m.groupValues[2].lowercase()
            val fuzzy = m.groupValues[3].isNotEmpty() || meridiem.isEmpty()
            val clock = buildClockSpec(rawHour, 0, meridiem, fuzzy, TimePrecision.HOUR) ?: continue
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.CLOCK_TIME,
                    clock = clock,
                    confidence = if (fuzzy) 0.78 else 0.94,
                    canRollDayIfPast = true,
                ),
            )
        }

        // 12. Compact 3-4 digit clock times ("730", "at 730", "730pm", "1130")
        for (m in CLOCK_COMPACT_REGEX.findAll(text)) {
            val digits = m.groupValues[1]
            val meridiem = m.groupValues[2].lowercase()
            val fuzzy = m.groupValues[3].isNotEmpty()
            val hasPrefix = m.value.trimStart().first().isLetter() || m.value.trimStart().first() == '@'
            // Bare 3-4 digit numbers like "730" are accepted as time if they have am/pm/ish, a prefix ("at 730"),
            // or a nearby date/day token (checked below via lookaround on valid hhmm).
            val hLen = digits.length - 2
            val rawHour = digits.substring(0, hLen).toIntOrNull() ?: continue
            val minute = digits.substring(hLen).toIntOrNull() ?: continue
            if (minute !in 0..59) continue
            if (rawHour !in 1..12) continue
            // Require either am/pm/ish, an "at/around/@" prefix, or a minute of 00/15/30/45 on a 3-digit time
            if (meridiem.isEmpty() && !fuzzy && !hasPrefix && minute !in setOf(0, 15, 30, 45)) continue
            val clock = buildClockSpec(rawHour, minute, meridiem, fuzzy, TimePrecision.MINUTE) ?: continue
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.CLOCK_TIME,
                    clock = clock,
                    confidence = if (meridiem.isNotEmpty() || hasPrefix) 0.88 else 0.76,
                    canRollDayIfPast = true,
                ),
            )
        }

        // 13. Bare "at 8" / "around 8"
        for (m in CLOCK_BARE_AT_REGEX.findAll(text)) {
            val rawHour = m.groupValues[1].toIntOrNull() ?: continue
            if (rawHour !in 1..12) continue
            val isFuzzy = m.value.lowercase().startsWith("around")
            val clock = buildClockSpec(rawHour, 0, "", isFuzzy, TimePrecision.HOUR) ?: continue
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.CLOCK_TIME,
                    clock = clock,
                    confidence = if (isFuzzy) 0.80 else 0.86,
                    canRollDayIfPast = true,
                ),
            )
        }

        // 14. Parts of day ("after work", "lunch", "dinner", "morning", "evening", ...)
        for (m in PART_OF_DAY_REGEX.findAll(text)) {
            val phrase = m.groupValues[1].lowercase().replace(Regex("\\s+"), " ")
            val pod = when (phrase) {
                "morning" -> PartOfDay.MORNING
                "lunch", "lunchtime" -> PartOfDay.LUNCH
                "afternoon" -> PartOfDay.AFTERNOON
                "after work" -> PartOfDay.AFTER_WORK
                "evening" -> PartOfDay.EVENING
                "dinner", "dinnertime" -> PartOfDay.DINNER
                "night" -> PartOfDay.NIGHT
                else -> continue
            }
            addIfFree(
                RawToken(
                    span = TextSpan(m.range.first, m.range.last + 1),
                    kind = TokenKind.PART_OF_DAY,
                    partOfDay = pod,
                    confidence = 0.82,
                    canRollDayIfPast = true,
                ),
            )
        }

        // Guarantee deterministic left-to-right ordering.
        found.sortBy { it.span.start }
        // Sanity: ignore zone warning (zone is used in resolveToken).
        checkNotNull(zone)
        return found
    }

    private fun mergeAdjacentTokens(text: String, tokens: List<RawToken>, ref: ZonedDateTime): List<RawToken> {
        val result = mutableListOf<RawToken>()
        var i = 0
        while (i < tokens.size) {
            var current = tokens[i]
            while (i + 1 < tokens.size) {
                val next = tokens[i + 1]
                val gap = text.substring(current.span.endExclusive, next.span.start)
                if (!CONNECTOR_REGEX.matches(gap)) break
                val combined = tryCombine(current, next) ?: break
                current = combined
                i++
            }
            result.add(current)
            i++
        }
        checkNotNull(ref)
        return result
    }

    private fun tryCombine(a: RawToken, b: RawToken): RawToken? {
        if (a.kind == TokenKind.RELATIVE || b.kind == TokenKind.RELATIVE) return null
        // Never combine two dates or two clock times.
        if (a.date != null && b.date != null) return null
        if (a.clock != null && b.clock != null) return null
        // Weekend ranges don't take a single clock time unless it's a single day.
        if (a.endDateExclusive != null && b.clock != null) return null
        if (b.endDateExclusive != null && a.clock != null) return null
        if (a.partOfDay != null && b.partOfDay != null && a.date == null && b.date == null) return null

        val date = a.date ?: b.date
        val endDateExcl = a.endDateExclusive ?: b.endDateExclusive
        val partOfDay = a.partOfDay ?: b.partOfDay
        val clock = a.clock ?: b.clock
        if (date == null && partOfDay == null && clock == null) return null

        val combinedSpan = TextSpan(a.span.start, b.span.endExclusive)
        val kind = when {
            clock != null -> TokenKind.CLOCK_TIME
            partOfDay != null -> TokenKind.PART_OF_DAY
            else -> TokenKind.DATE
        }
        return RawToken(
            span = combinedSpan,
            kind = kind,
            date = date,
            endDateExclusive = endDateExcl,
            partOfDay = partOfDay,
            clock = clock,
            confidence = minOf(0.98, maxOf(a.confidence, b.confidence)),
            canRollWeekIfPast = a.canRollWeekIfPast || b.canRollWeekIfPast,
            canRollDayIfPast = date == null && (a.canRollDayIfPast || b.canRollDayIfPast),
        )
    }

    private fun resolveToken(token: RawToken, ref: ZonedDateTime): TimeMention {
        val zone = ref.zone
        val refDate = ref.toLocalDate()

        if (token.kind == TokenKind.RELATIVE && token.resolvedStart != null && token.resolvedEnd != null) {
            return TimeMention(
                span = token.span,
                start = token.resolvedStart,
                end = token.resolvedEnd,
                precision = token.relativePrecision ?: TimePrecision.HOUR,
                confidence = token.confidence,
            )
        }

        var date = token.date ?: refDate

        // Clock time takes highest precision.
        val clock = token.clock
        if (clock != null) {
            val resolvedHour = resolveHour(clock, token.partOfDay)
            val localTime = LocalTime.of(resolvedHour, clock.minute)
            var start = ZonedDateTime.of(date, localTime, zone)
            if (start.isBefore(ref)) {
                if (token.canRollWeekIfPast) {
                    date = date.plusWeeks(1)
                    start = ZonedDateTime.of(date, localTime, zone)
                } else if (token.canRollDayIfPast) {
                    date = date.plusDays(1)
                    start = ZonedDateTime.of(date, localTime, zone)
                }
            }
            val end = if (clock.precision == TimePrecision.HOUR) start.plusHours(1) else start
            return TimeMention(
                span = token.span,
                start = start,
                end = end,
                precision = clock.precision,
                confidence = token.confidence,
            )
        }

        // Part-of-day window.
        val pod = token.partOfDay
        if (pod != null) {
            val startTime = LocalTime.of(pod.startHour, pod.startMin)
            val endTime = LocalTime.of(pod.endHour, pod.endMin)
            var start = ZonedDateTime.of(date, startTime, zone)
            var end = ZonedDateTime.of(date, endTime, zone)
            if (end.isBefore(ref)) {
                if (token.canRollWeekIfPast) {
                    date = date.plusWeeks(1)
                    start = ZonedDateTime.of(date, startTime, zone)
                    end = ZonedDateTime.of(date, endTime, zone)
                } else if (token.canRollDayIfPast) {
                    date = date.plusDays(1)
                    start = ZonedDateTime.of(date, startTime, zone)
                    end = ZonedDateTime.of(date, endTime, zone)
                }
            }
            return TimeMention(
                span = token.span,
                start = start,
                end = end,
                precision = TimePrecision.PART_OF_DAY,
                confidence = token.confidence,
            )
        }

        // Full day or multi-day window (e.g. weekend or next week).
        val endDateExcl = token.endDateExclusive ?: date.plusDays(1)
        val start = date.atStartOfDay(zone)
        val end = endDateExcl.atStartOfDay(zone)
        return TimeMention(
            span = token.span,
            start = start,
            end = end,
            precision = TimePrecision.DAY,
            confidence = token.confidence,
        )
    }

    private fun resolveHour(clock: ClockSpec, pod: PartOfDay?): Int {
        if (clock.explicitMeridiem || clock.is24Hour) return clock.hour
        // No AM/PM specified on 1..12:
        if (clock.hour == 12) return 12
        if (pod?.isMorning == true && clock.hour in 5..11) return clock.hour
        // Social plan default: 1..11 without AM/PM means PM (evening/afternoon), so "at 8" -> 20:00.
        return clock.hour + 12
    }

    private fun buildClockSpec(
        rawHour: Int,
        minute: Int,
        meridiem: String,
        isFuzzy: Boolean,
        precision: TimePrecision,
    ): ClockSpec? {
        return when (meridiem) {
            "am" -> {
                if (rawHour !in 1..12) return null
                val h = if (rawHour == 12) 0 else rawHour
                ClockSpec(h, minute, explicitMeridiem = true, is24Hour = false, isFuzzy = isFuzzy, precision = precision)
            }
            "pm" -> {
                if (rawHour !in 1..12) return null
                val h = if (rawHour == 12) 12 else rawHour + 12
                ClockSpec(h, minute, explicitMeridiem = true, is24Hour = false, isFuzzy = isFuzzy, precision = precision)
            }
            else -> {
                if (rawHour in 13..23) {
                    ClockSpec(rawHour, minute, explicitMeridiem = false, is24Hour = true, isFuzzy = isFuzzy, precision = precision)
                } else if (rawHour == 0) {
                    ClockSpec(0, minute, explicitMeridiem = false, is24Hour = true, isFuzzy = isFuzzy, precision = precision)
                } else if (rawHour in 1..12) {
                    ClockSpec(rawHour, minute, explicitMeridiem = false, is24Hour = false, isFuzzy = isFuzzy, precision = precision)
                } else {
                    null
                }
            }
        }
    }

    private fun resolveWeekday(target: DayOfWeek, modifier: String, refDate: LocalDate): LocalDate {
        return if (modifier == "next") {
            val nextMonday = refDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1)
            nextMonday.plusDays((target.value - 1).toLong())
        } else {
            val daysAhead = (target.value - refDate.dayOfWeek.value + 7) % 7
            refDate.plusDays(daysAhead.toLong())
        }
    }

    private fun resolveMonthDay(month: Month, day: Int, explicitYear: Int?, refDate: LocalDate): LocalDate? {
        if (explicitYear != null) {
            return runCatching { LocalDate.of(explicitYear, month, day) }.getOrNull()
        }
        val candidateYear = refDate.year
        val thisYear = tryLocalDate(candidateYear, month, day)
        if (thisYear != null && !thisYear.isBefore(refDate)) return thisYear
        // Roll forward to the next valid year (handles Dec 31 -> "Jan 2" and Feb 29 leap years).
        for (offset in 1..4) {
            val next = tryLocalDate(candidateYear + offset, month, day)
            if (next != null && !next.isBefore(refDate)) return next
        }
        return null
    }

    private fun resolveOrdinalDay(day: Int, refDate: LocalDate): LocalDate? {
        var year = refDate.year
        var month = refDate.monthValue
        for (step in 0..12) {
            val maxDay = Month.of(month).length(Year.isLeap(year.toLong()))
            if (day <= maxDay) {
                val candidate = LocalDate.of(year, month, day)
                if (!candidate.isBefore(refDate)) return candidate
            }
            month++
            if (month > 12) {
                month = 1
                year++
            }
        }
        return null
    }

    private fun tryLocalDate(year: Int, month: Month, day: Int): LocalDate? {
        val maxDay = month.length(Year.isLeap(year.toLong()))
        return if (day in 1..maxDay) LocalDate.of(year, month, day) else null
    }
}
