package app.parlance.core.replycheck

import java.time.Instant

enum class MessageSender { ME, THEM }

/**
 * One recent chat message used as context when checking a draft. [toString] omits [text].
 */
data class RecentMessage(
    val sender: MessageSender,
    val text: String,
    val timestamp: Instant? = null,
) {
    override fun toString(): String = "RecentMessage(sender=$sender, hasTimestamp=${timestamp != null})"
}

/**
 * Character span `[start, endExclusive)` inside the draft. Stores indices only, never text.
 */
data class TextSpan(
    val start: Int,
    val endExclusive: Int,
) {
    init {
        require(start >= 0) { "Span start must be non-negative." }
        require(endExclusive >= start) { "Span endExclusive must be >= start." }
    }

    override fun toString(): String = "TextSpan($start..$endExclusive)"
}

enum class TipSeverity { INFO, CAUTION }

/**
 * Gentle, advisory tip categories. Never blocks sending and never rewrites the draft.
 */
enum class ReplyTipKind(
    val defaultSeverity: TipSeverity,
    val explanation: String,
) {
    PRESSURE(
        TipSeverity.CAUTION,
        "This could feel like pressure to reply; a relaxed, no-rush note is kinder and avoids putting them on the spot.",
    ),
    MUCH_LONGER_THAN_THEIRS(
        TipSeverity.INFO,
        "This draft is much longer than their recent messages; keeping it a bit shorter could make it easier to answer.",
    ),
    MULTIPLE_QUESTIONS(
        TipSeverity.INFO,
        "You are asking several questions at once; picking one or two might make replying feel lighter.",
    ),
    DOUBLE_TEXTING(
        TipSeverity.INFO,
        "You already sent the last message; giving them a little room to answer first could feel more comfortable.",
    ),
    LOW_EFFORT_AFTER_GAP(
        TipSeverity.INFO,
        "After a quiet stretch, a bare opener can be tricky to reply to; adding a small detail or question might help.",
    ),
    REPEATED_MESSAGE(
        TipSeverity.INFO,
        "This is very close to a message you sent recently; trying a fresh thought could land better.",
    ),
    ALL_CAPS(
        TipSeverity.INFO,
        "ALL CAPS can sometimes come across louder than you meant.",
    ),
    EXCESSIVE_PUNCTUATION(
        TipSeverity.INFO,
        "A long run of punctuation can read more intense than intended.",
    ),
    EMOJI_MISMATCH(
        TipSeverity.INFO,
        "The number of emoji here is quite different from your usual style and theirs.",
    ),
    SELF_DEPRECATION(
        TipSeverity.INFO,
        "No need to put yourself down; a warm, steady tone usually feels much better.",
    ),
    NOT_SOUNDING_LIKE_YOU(
        TipSeverity.INFO,
        "This reads a bit differently from how you usually write (for example capitalization, periods or phrasing).",
    ),
}

/**
 * One advisory tip pointing to character [spans] in the draft. [toString] never prints draft text.
 */
data class ReplyTip(
    val kind: ReplyTipKind,
    val severity: TipSeverity = kind.defaultSeverity,
    val spans: List<TextSpan> = emptyList(),
) {
    val explanation: String get() = kind.explanation

    override fun toString(): String = "ReplyTip(kind=$kind, severity=$severity, spans=$spans)"
}
