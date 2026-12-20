package app.parlance.core.followups

import app.parlance.core.momentum.ConversationStage
import app.parlance.core.momentum.MomentumAnalyzer
import app.parlance.core.momentum.Sender
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Organizes active conversations for the §11 relationship dashboard on top of `:core:momentum`,
 * enforcing healthy limits:
 * - At most [DEFAULT_DAILY_SUGGESTION_LIMIT] (5) follow-up suggestions per day by default.
 * - Snoozed conversations remain hidden until [ConversationThread.snoozedUntil] has elapsed.
 * - Conversations where the owner has sent 2 or more consecutive messages without a reply
 *   (double-texted) **never** appear as a follow-up suggestion (`shouldSuggestFollowUp = false`,
 *   `checkInLaterAt = null`, excluded from [FollowUpPlan.suggestedFollowUps]).
 * - All suggested `CHECK_IN_LATER` times respect the caller's [ZonedDateTime] time zone and snap
 *   into daytime hours (`09:00`–`20:00` local wall time).
 */
object FollowUpPlanner {
    const val DEFAULT_DAILY_SUGGESTION_LIMIT: Int = 5

    private val QUIET_THRESHOLD: Duration = Duration.ofHours(72)
    private val DAYTIME_START: LocalTime = LocalTime.of(9, 0)
    private val DAYTIME_END: LocalTime = LocalTime.of(20, 0)

    fun build(
        threads: List<ConversationThread>,
        now: ZonedDateTime,
        dailySuggestionLimit: Int = DEFAULT_DAILY_SUGGESTION_LIMIT,
        alreadySuggestedToday: Int = 0,
    ): FollowUpPlan {
        require(dailySuggestionLimit >= 0) { "dailySuggestionLimit must be non-negative." }
        require(alreadySuggestedToday >= 0) { "alreadySuggestedToday must be non-negative." }

        val seenIds = HashSet<String>(threads.size)
        for (thread in threads) {
            require(seenIds.add(thread.personId)) { "Duplicate personId: ${thread.personId}" }
        }

        val nowInstant = now.toInstant()
        var snoozedCount = 0
        val byGroup = FollowUpGroup.entries.associateWith { mutableListOf<FollowUpEntry>() }

        for (thread in threads.sortedBy { it.personId }) {
            if (thread.snoozedUntil != null && thread.snoozedUntil.isAfter(nowInstant)) {
                snoozedCount++
                continue
            }

            val knownMessages = thread.messages.filter { it.sender == Sender.ME || it.sender == Sender.THEM }
            if (knownMessages.isEmpty()) continue

            val report = MomentumAnalyzer.analyze(thread.messages, nowInstant)
            val lastMsg = knownMessages.last()
            val lastTs = knownMessages.lastOrNull { it.timestamp != null }?.timestamp
            val waiting = if (lastTs != null) {
                val d = Duration.between(lastTs, nowInstant)
                if (d.isNegative) Duration.ZERO else d
            } else {
                null
            }

            val doubleTexted = report.balance.consecutiveMeMessagesWithoutReply >= 2
            val isLongQuiet = (waiting != null && waiting >= QUIET_THRESHOLD) ||
                (waiting == null && report.stage.stage == ConversationStage.QUIET) ||
                (report.balance.consecutiveMeMessagesWithoutReply >= 3 &&
                    (waiting == null || waiting >= Duration.ofHours(24)))

            val group = when {
                report.stage.stage == ConversationStage.PLANNING && !isLongQuiet -> FollowUpGroup.PLANNED
                isLongQuiet -> FollowUpGroup.GONE_QUIET
                lastMsg.sender == Sender.THEM -> FollowUpGroup.YOUR_TURN
                else -> FollowUpGroup.WAITING_ON_THEM
            }

            val reason = when {
                doubleTexted -> FollowUpReason.GIVE_SPACE_AFTER_DOUBLE_TEXT
                group == FollowUpGroup.PLANNED -> FollowUpReason.PLAN_TO_CONFIRM
                group == FollowUpGroup.YOUR_TURN && report.balance.unansweredQuestionFromThem ->
                    FollowUpReason.THEIR_QUESTION_UNANSWERED
                group == FollowUpGroup.YOUR_TURN && report.stage.stage == ConversationStage.AFTER_DATE ->
                    FollowUpReason.AFTER_DATE_FOLLOW_UP
                group == FollowUpGroup.YOUR_TURN -> FollowUpReason.THEY_WROTE_LAST
                group == FollowUpGroup.GONE_QUIET -> FollowUpReason.QUIET_CHECK_IN
                else -> FollowUpReason.WAITING_FOR_THEIR_REPLY
            }

            // Healthy follow-up rule: never suggest messaging someone who hasn't replied to 2+ messages,
            // and never nudge while simply waiting on them in an active exchange.
            val canSuggest = !doubleTexted && group != FollowUpGroup.WAITING_ON_THEM

            val checkInAt = when {
                doubleTexted -> null
                group == FollowUpGroup.YOUR_TURN -> snapToDaytime(now)
                group == FollowUpGroup.PLANNED -> snapToDaytime(now.plusHours(4))
                group == FollowUpGroup.GONE_QUIET -> snapToDaytime(now.plusHours(24))
                else -> snapToDaytime(now.plusHours(48))
            }

            val entry = FollowUpEntry(
                personId = thread.personId,
                group = group,
                reason = reason,
                stage = report.stage.stage,
                unansweredQuestion = report.balance.unansweredQuestionFromThem,
                waitingDuration = waiting,
                shouldSuggestFollowUp = canSuggest,
                checkInLaterAt = checkInAt,
            )
            byGroup.getValue(group).add(entry)
        }

        val sortedGroups = byGroup.mapValues { (group, list) ->
            sortGroupEntries(group, list)
        }

        val remainingQuota = maxOf(0, dailySuggestionLimit - alreadySuggestedToday)
        val suggestions = listOf(
            FollowUpGroup.YOUR_TURN,
            FollowUpGroup.PLANNED,
            FollowUpGroup.GONE_QUIET,
        ).flatMap { group ->
            sortedGroups.getValue(group).filter { it.shouldSuggestFollowUp }
        }.take(remainingQuota)

        return FollowUpPlan(
            groups = sortedGroups,
            suggestedFollowUps = suggestions,
            snoozedCount = snoozedCount,
        )
    }

    private fun sortGroupEntries(group: FollowUpGroup, entries: List<FollowUpEntry>): List<FollowUpEntry> {
        val comparator = when (group) {
            FollowUpGroup.GONE_QUIET -> compareByDescending<FollowUpEntry> { it.shouldSuggestFollowUp }
                .thenByDescending { it.unansweredQuestion }
                .thenBy { stagePriority(it.stage) }
                // Fresher quiet chats first so recently faded conversations surface before old ones.
                .thenBy { it.waitingDuration ?: Duration.ofDays(3650) }
                .thenBy { it.personId }
            else -> compareByDescending<FollowUpEntry> { it.unansweredQuestion }
                .thenBy { stagePriority(it.stage) }
                .thenByDescending { it.waitingDuration ?: Duration.ZERO }
                .thenBy { it.personId }
        }
        return entries.sortedWith(comparator)
    }

    private fun stagePriority(stage: ConversationStage): Int = when (stage) {
        ConversationStage.PLANNING -> 0
        ConversationStage.AFTER_DATE -> 1
        ConversationStage.READY_TO_ASK_OUT -> 2
        ConversationStage.GETTING_TO_KNOW -> 3
        ConversationStage.NEW_MATCH -> 4
        ConversationStage.QUIET -> 5
    }

    private fun snapToDaytime(target: ZonedDateTime): ZonedDateTime {
        val localTime = target.toLocalTime()
        return when {
            localTime.isBefore(DAYTIME_START) ->
                ZonedDateTime.of(target.toLocalDate(), DAYTIME_START, target.zone)
            !localTime.isBefore(DAYTIME_END) ->
                ZonedDateTime.of(target.toLocalDate().plusDays(1), DAYTIME_START, target.zone)
            else -> target
        }
    }
}
