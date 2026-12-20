package app.parlance.core.momentum

import java.time.Duration
import java.time.Instant

enum class Sender { ME, THEM, UNKNOWN }

/**
 * One chat message in chronological order (oldest first). [toString] never prints [text].
 */
data class ChatMessage(
    val sender: Sender,
    val text: String,
    val timestamp: Instant? = null,
) {
    override fun toString(): String = "ChatMessage(sender=$sender, hasTimestamp=${timestamp != null})"
}

/**
 * Quantitative balance metrics across the conversation. Holds numbers and flags only, never text.
 */
data class ConversationBalance(
    val meMessageCount: Int,
    val themMessageCount: Int,
    val unknownMessageCount: Int,
    val meMessageShare: Double,
    val themMessageShare: Double,
    val meWordShare: Double,
    val themWordShare: Double,
    val meQuestionCount: Int,
    val themQuestionCount: Int,
    val meQuestionShare: Double,
    val themQuestionShare: Double,
    val unansweredQuestionFromThem: Boolean,
    val consecutiveMeMessagesWithoutReply: Int,
    val timeSinceTheirLastMessage: Duration?,
)

enum class ReplyTrend {
    SPEEDING_UP,
    STEADY,
    SLOWING_DOWN,
    INSUFFICIENT_DATA,
}

/**
 * Reply-time summary. Medians and trend are reported only when enough timestamped turns exist.
 */
data class ConversationTiming(
    val meMedianReplyTime: Duration?,
    val themMedianReplyTime: Duration?,
    val meReplySampleCount: Int,
    val themReplySampleCount: Int,
    val themTrend: ReplyTrend,
)

enum class ConversationStage {
    NEW_MATCH,
    GETTING_TO_KNOW,
    READY_TO_ASK_OUT,
    PLANNING,
    AFTER_DATE,
    QUIET,
}

enum class StageEvidence {
    FEW_MESSAGES,
    BACK_AND_FORTH_EXCHANGE,
    WARM_BALANCED_ENGAGEMENT,
    PLAN_LANGUAGE_PRESENT,
    POST_DATE_LANGUAGE_PRESENT,
    LONG_SILENCE,
    UNANSWERED_STREAK,
    TIMING_SLOWING_DOWN,
}

data class StageAssessment(
    val stage: ConversationStage,
    val confidence: Double,
    val evidence: List<StageEvidence>,
) {
    init {
        require(confidence.isFinite() && confidence in 0.0..1.0) { "Confidence must be in 0.0..1.0." }
    }
}

enum class NextStep {
    ANSWER_THEIR_QUESTION,
    ASK_A_QUESTION,
    SHARE_SOMETHING,
    SUGGEST_A_DATE,
    CONFIRM_THE_PLAN,
    GIVE_SPACE,
    CHECK_IN_LATER,
}

/**
 * Fixed, tentative explanations that treat the other person's feelings as possibilities ("might" /
 * "could") and never suggest manipulation, waiting games or pressure.
 */
enum class NextStepReason(val explanation: String) {
    THEIR_QUESTION_WAITING(
        "They asked a question you have not replied to yet; answering it directly could keep things easy.",
    ),
    LOW_QUESTION_BALANCE(
        "They have asked most of the questions so far; asking something light back might keep the chat balanced.",
    ),
    HIGH_QUESTION_BALANCE(
        "You have asked most of the questions lately; sharing a short thought or story could feel more natural.",
    ),
    GOOD_MOMENTUM_FOR_DATE(
        "The exchange looks warm and balanced; suggesting a simple meetup could be a good next step.",
    ),
    PLAN_NEEDS_CONFIRMATION(
        "A meetup plan came up recently; confirming a time or place might make it easy to settle.",
    ),
    FOLLOW_UP_AFTER_DATE(
        "It looks like you might have met recently; sharing a brief note about what you enjoyed could feel warm.",
    ),
    MULTIPLE_UNANSWERED_MESSAGES(
        "You have sent a few messages in a row; they might be busy, so giving a little space could help.",
    ),
    CONVERSATION_WENT_QUIET(
        "Things have been quiet for a while; they might just be caught up, so a relaxed check-in later could work.",
    ),
    EARLY_WARM_UP(
        "The chat is still new; sharing something easy to reply to or asking a light question might open it up.",
    ),
}

data class NextStepSuggestion(
    val step: NextStep,
    val reason: NextStepReason,
    val suggestedDelay: Duration? = null,
)

/**
 * Full "What now?" report. Contains numbers and enums only, never chat text.
 */
data class MomentumReport(
    val balance: ConversationBalance,
    val timing: ConversationTiming,
    val stage: StageAssessment,
    val nextSteps: List<NextStepSuggestion>,
) {
    override fun toString(): String =
        "MomentumReport(stage=${stage.stage}, nextSteps=${nextSteps.size})"
}
