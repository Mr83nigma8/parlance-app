package app.parlance.core.followups

import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.ConversationStage
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

/**
 * One conversation passed to [FollowUpPlanner]. [toString] omits message text.
 */
data class ConversationThread(
    val personId: String,
    val messages: List<ChatMessage>,
    val snoozedUntil: Instant? = null,
) {
    init {
        require(personId.isNotBlank()) { "personId must not be blank." }
    }

    override fun toString(): String =
        "ConversationThread(personId=$personId, messages=${messages.size}, snoozed=${snoozedUntil != null})"
}

enum class FollowUpGroup {
    YOUR_TURN,
    PLANNED,
    WAITING_ON_THEM,
    GONE_QUIET,
}

enum class FollowUpReason {
    THEIR_QUESTION_UNANSWERED,
    THEY_WROTE_LAST,
    PLAN_TO_CONFIRM,
    AFTER_DATE_FOLLOW_UP,
    WAITING_FOR_THEIR_REPLY,
    QUIET_CHECK_IN,
    GIVE_SPACE_AFTER_DOUBLE_TEXT,
}

/**
 * One prioritized conversation entry. Contains opaque [personId], enums and timings only — never text.
 */
data class FollowUpEntry(
    val personId: String,
    val group: FollowUpGroup,
    val reason: FollowUpReason,
    val stage: ConversationStage,
    val unansweredQuestion: Boolean,
    val waitingDuration: Duration?,
    val shouldSuggestFollowUp: Boolean,
    val checkInLaterAt: ZonedDateTime?,
) {
    override fun toString(): String =
        "FollowUpEntry(personId=$personId, group=$group, reason=$reason, suggest=$shouldSuggestFollowUp)"
}

/**
 * Grouped dashboard view plus the daily-capped healthy [suggestedFollowUps] shortlist.
 * [toString] reports counts only.
 */
data class FollowUpPlan(
    val groups: Map<FollowUpGroup, List<FollowUpEntry>>,
    val suggestedFollowUps: List<FollowUpEntry>,
    val snoozedCount: Int,
) {
    fun entriesFor(group: FollowUpGroup): List<FollowUpEntry> = groups[group].orEmpty()

    override fun toString(): String =
        "FollowUpPlan(suggested=${suggestedFollowUps.size}, snoozed=$snoozedCount, totalGrouped=${groups.values.sumOf { it.size }})"
}
