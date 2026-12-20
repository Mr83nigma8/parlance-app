package app.parlance.core.timeparse

import java.time.ZonedDateTime

/**
 * Character span `[start, endExclusive)` inside the input message. Stores indices only, never text.
 */
data class TextSpan(
    val start: Int,
    val endExclusive: Int,
) {
    init {
        require(start >= 0) { "Span start must be non-negative." }
        require(endExclusive >= start) { "Span endExclusive must be >= start." }
    }

    val length: Int get() = endExclusive - start

    override fun toString(): String = "TextSpan($start..$endExclusive)"
}

enum class TimePrecision {
    DAY,
    PART_OF_DAY,
    HOUR,
    MINUTE,
}

/**
 * A resolved time expression found in a chat message. Never stores message text.
 */
data class TimeMention(
    val span: TextSpan,
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val precision: TimePrecision,
    val confidence: Double,
) {
    init {
        require(!end.isBefore(start)) { "Mention end must not precede start." }
        require(confidence.isFinite() && confidence in 0.0..1.0) { "Confidence must be in 0.0..1.0." }
    }

    override fun toString(): String =
        "TimeMention(span=$span, precision=$precision, confidence=$confidence)"
}

enum class PlanCategory {
    COFFEE,
    DRINKS,
    DINNER,
    MOVIE,
    WALK,
    OTHER,
}

/**
 * A detected meetup proposal linked to a resolved [TimeMention]. Holds indices and enums only.
 */
data class PlanCandidate(
    val mention: TimeMention,
    val category: PlanCategory,
    val confidence: Double,
) {
    init {
        require(confidence.isFinite() && confidence in 0.0..1.0) { "Confidence must be in 0.0..1.0." }
    }

    override fun toString(): String =
        "PlanCandidate(span=${mention.span}, category=$category, confidence=$confidence)"
}

/**
 * Combined time mentions and plan candidates for one message. [toString] reports counts only.
 */
data class TimeParseResult(
    val mentions: List<TimeMention>,
    val plans: List<PlanCandidate>,
) {
    override fun toString(): String =
        "TimeParseResult(mentions=${mentions.size}, plans=${plans.size})"
}
