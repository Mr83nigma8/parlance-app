package app.parlance.core.momentum

import java.time.Duration
import java.time.Instant

/**
 * Heuristic "What now?" conversation analyzer for §8 and §11.
 *
 * ### Stage classification rules (evaluated in priority order)
 * 1. [ConversationStage.QUIET]: no reply from `THEM` for at least 72 hours (when timestamps and
 *    `now` are supplied), or 3+ consecutive `ME` messages without a reply after 24+ hours of
 *    silence, unless a concrete plan was just proposed in the latest message.
 * 2. [ConversationStage.AFTER_DATE]: any of the latest 4 messages contains post-date language
 *    (e.g. "had a great time", "thanks for tonight", "made it home safe", "great meeting you").
 * 3. [ConversationStage.PLANNING]: any of the latest 6 messages combines scheduling/time words
 *    with a meetup cue (e.g. "grab drinks Friday", "see you at 7", "coffee Saturday").
 * 4. [ConversationStage.NEW_MATCH]: 4 or fewer known-sender (`ME` + `THEM`) messages, or fewer
 *    than 2 back-and-forth exchanges.
 * 5. [ConversationStage.READY_TO_ASK_OUT]: at least 8 known-sender messages with at least 3
 *    exchanges, balanced participation (`meMessageShare` in `0.30..0.70`), both sides contributing
 *    questions or multi-word replies, and their reply timing not slowing down sharply.
 * 6. [ConversationStage.GETTING_TO_KNOW]: active ongoing conversation building rapport.
 */
object MomentumAnalyzer {
    internal const val MIN_TIMING_SAMPLES = 2
    internal const val MIN_TREND_SAMPLES = 4

    private val QUIET_SILENCE: Duration = Duration.ofHours(72)
    private val STREAK_SILENCE: Duration = Duration.ofHours(24)
    private val MIN_TREND_DELTA: Duration = Duration.ofMinutes(2)

    private val WORD_REGEX = Regex("[\\p{L}\\p{N}]+(?:['’\\-][\\p{L}\\p{N}]+)*")
    private val IMPLICIT_QUESTION_REGEX = Regex(
        "^(?:(?:hey|hi|hello|yo)[,!\\s]+)?(?:(?:are|do|did|can|could|would|will|have|is|should)\\s+(?:you|u|we)\\b|(?:what|where|when|why|how)\\s+(?:are|is|do|did|can|would|time|about|r|u)\\b|(?:what's|whats|how's|hows|wyd|wbu|hbu)\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val QUESTION_SHORTHAND_REGEX = Regex("\\b(?:wyd|wbu|hbu|wdym|wym)\\b", RegexOption.IGNORE_CASE)

    private val AFTER_DATE_REGEX = Regex(
        "\\b(?:had\\s+(?:a\\s+|such\\s+a\\s+)?(?:great|fun|lovely|nice|good|wonderful)\\s+time|(?:great|nice|lovely|so\\s+good)\\s+meeting\\s+(?:you|u)|thanks\\s+for\\s+(?:tonight|dinner|drinks|coffee|today|lunch)|(?:made\\s+it|got)\\s+home\\s+safe|fun\\s+tonight|enjoyed\\s+(?:tonight|today|meeting)|do\\s+it\\s+again\\s+soon)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val PLAN_ACTIVITY_REGEX = Regex(
        "\\b(?:coffee|drinks?|dinner|lunch|tacos?|sushi|pizza|restaurant|movie|walk|hike|meet(?:\\s+up)?|grab\\s+(?:a\\s+bite|food|coffee|drinks?|dinner|lunch)|see\\s+(?:you|u)\\s+(?:at|on|then|there|tonight|tomorrow)|sounds\\s+like\\s+a\\s+plan|work\\s+for\\s+(?:you|u)|reservation|table\\s+for)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val PLAN_TIME_REGEX = Regex(
        "\\b(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tue|wed|thu|fri|sat|sun|tonight|2nite|tomorrow|tmrw|weekend|after\\s+work|\\d{1,2}:\\d{2}|\\d{1,2}\\s*(?:am|pm)|at\\s+\\d{1,2})\\b",
        RegexOption.IGNORE_CASE,
    )

    fun analyze(messages: List<ChatMessage>, now: Instant? = null): MomentumReport {
        val balance = computeBalance(messages, now)
        val timing = computeTiming(messages)
        val exchanges = countExchanges(messages)
        val stage = classifyStage(messages, balance, timing, exchanges)
        val nextSteps = suggestNextSteps(balance, timing, stage)
        return MomentumReport(
            balance = balance,
            timing = timing,
            stage = stage,
            nextSteps = nextSteps,
        )
    }

    private fun computeBalance(messages: List<ChatMessage>, now: Instant?): ConversationBalance {
        var meMsgs = 0
        var themMsgs = 0
        var unknownMsgs = 0
        var meWords = 0
        var themWords = 0
        var meQuestions = 0
        var themQuestions = 0

        for (msg in messages) {
            val wordCount = WORD_REGEX.findAll(msg.text).count()
            val asksQuestion = isQuestion(msg.text)
            when (msg.sender) {
                Sender.ME -> {
                    meMsgs++
                    meWords += wordCount
                    if (asksQuestion) meQuestions++
                }
                Sender.THEM -> {
                    themMsgs++
                    themWords += wordCount
                    if (asksQuestion) themQuestions++
                }
                Sender.UNKNOWN -> unknownMsgs++
            }
        }

        val knownMsgs = meMsgs + themMsgs
        val knownWords = meWords + themWords
        val knownQuestions = meQuestions + themQuestions

        // Trailing ME messages since the last THEM message (UNKNOWN ignored).
        var consecutiveMe = 0
        for (i in messages.lastIndex downTo 0) {
            when (messages[i].sender) {
                Sender.ME -> consecutiveMe++
                Sender.THEM -> break
                Sender.UNKNOWN -> continue
            }
        }

        // Unanswered question from THEM: at least one THEM message after the last ME message asks a question.
        var unansweredFromThem = false
        for (i in messages.lastIndex downTo 0) {
            when (messages[i].sender) {
                Sender.ME -> break
                Sender.THEM -> if (isQuestion(messages[i].text)) {
                    unansweredFromThem = true
                    break
                }
                Sender.UNKNOWN -> continue
            }
        }

        val lastThemTimestamp = messages.lastOrNull { it.sender == Sender.THEM && it.timestamp != null }?.timestamp
        val timeSinceTheirLast = if (now != null && lastThemTimestamp != null) {
            val d = Duration.between(lastThemTimestamp, now)
            if (d.isNegative) Duration.ZERO else d
        } else {
            null
        }

        return ConversationBalance(
            meMessageCount = meMsgs,
            themMessageCount = themMsgs,
            unknownMessageCount = unknownMsgs,
            meMessageShare = share(meMsgs, knownMsgs),
            themMessageShare = share(themMsgs, knownMsgs),
            meWordShare = share(meWords, knownWords),
            themWordShare = share(themWords, knownWords),
            meQuestionCount = meQuestions,
            themQuestionCount = themQuestions,
            meQuestionShare = share(meQuestions, knownQuestions),
            themQuestionShare = share(themQuestions, knownQuestions),
            unansweredQuestionFromThem = unansweredFromThem,
            consecutiveMeMessagesWithoutReply = consecutiveMe,
            timeSinceTheirLastMessage = timeSinceTheirLast,
        )
    }

    private fun computeTiming(messages: List<ChatMessage>): ConversationTiming {
        val meReplies = mutableListOf<Duration>()
        val themReplies = mutableListOf<Duration>()

        var lastSender: Sender? = null
        var lastTimestamp: Instant? = null

        for (msg in messages) {
            if (msg.sender == Sender.UNKNOWN) continue
            val ts = msg.timestamp
            if (lastSender != null && lastSender != msg.sender && lastTimestamp != null && ts != null) {
                val delta = Duration.between(lastTimestamp, ts)
                if (!delta.isNegative) {
                    if (msg.sender == Sender.ME) meReplies.add(delta) else themReplies.add(delta)
                }
            }
            // Anchor reply latency to the first message of a burst, updating timestamp on each switch
            // or keeping the most recent message of the previous sender.
            if (lastSender != msg.sender) {
                lastSender = msg.sender
                lastTimestamp = ts
            } else if (ts != null) {
                lastTimestamp = ts
            }
        }

        val meMedian = if (meReplies.size >= MIN_TIMING_SAMPLES) medianDuration(meReplies) else null
        val themMedian = if (themReplies.size >= MIN_TIMING_SAMPLES) medianDuration(themReplies) else null
        val trend = computeTrend(themReplies)

        return ConversationTiming(
            meMedianReplyTime = meMedian,
            themMedianReplyTime = themMedian,
            meReplySampleCount = meReplies.size,
            themReplySampleCount = themReplies.size,
            themTrend = trend,
        )
    }

    private fun computeTrend(samples: List<Duration>): ReplyTrend {
        if (samples.size < MIN_TREND_SAMPLES) return ReplyTrend.INSUFFICIENT_DATA
        val mid = samples.size / 2
        val earlier = medianDuration(samples.subList(0, mid)).toSeconds().toDouble()
        val recent = medianDuration(samples.subList(mid, samples.size)).toSeconds().toDouble()
        val diffSeconds = kotlin.math.abs(recent - earlier)
        if (diffSeconds < MIN_TREND_DELTA.toSeconds()) return ReplyTrend.STEADY

        return when {
            earlier > 0.0 && recent <= earlier * 0.65 -> ReplyTrend.SPEEDING_UP
            earlier > 0.0 && recent >= earlier * 1.55 -> ReplyTrend.SLOWING_DOWN
            earlier == 0.0 && recent >= MIN_TREND_DELTA.toSeconds() -> ReplyTrend.SLOWING_DOWN
            else -> ReplyTrend.STEADY
        }
    }

    private fun medianDuration(durations: List<Duration>): Duration {
        val sorted = durations.sorted()
        val n = sorted.size
        return if (n % 2 == 1) {
            sorted[n / 2]
        } else {
            val a = sorted[n / 2 - 1].toMillis()
            val b = sorted[n / 2].toMillis()
            Duration.ofMillis((a + b) / 2)
        }
    }

    private fun countExchanges(messages: List<ChatMessage>): Int {
        var switches = 0
        var prev: Sender? = null
        for (msg in messages) {
            if (msg.sender == Sender.UNKNOWN) continue
            if (prev != null && prev != msg.sender) switches++
            prev = msg.sender
        }
        return switches
    }

    private fun classifyStage(
        messages: List<ChatMessage>,
        balance: ConversationBalance,
        timing: ConversationTiming,
        exchanges: Int,
    ): StageAssessment {
        val knownCount = balance.meMessageCount + balance.themMessageCount
        val recentFour = messages.takeLast(4)
        val recentSix = messages.takeLast(6)

        val hasAfterDate = recentFour.any { AFTER_DATE_REGEX.containsMatchIn(it.text) }
        val hasPlan = recentSix.any { PLAN_ACTIVITY_REGEX.containsMatchIn(it.text) && PLAN_TIME_REGEX.containsMatchIn(it.text) } ||
            (recentSix.any { PLAN_ACTIVITY_REGEX.containsMatchIn(it.text) } && recentSix.any { PLAN_TIME_REGEX.containsMatchIn(it.text) })

        val silence = balance.timeSinceTheirLastMessage
        val isLongSilence = silence != null && silence >= QUIET_SILENCE
        val isStreakSilence = balance.consecutiveMeMessagesWithoutReply >= 3 &&
            (silence == null || silence >= STREAK_SILENCE)

        if (isLongSilence || isStreakSilence) {
            val evidence = buildList {
                if (isLongSilence) add(StageEvidence.LONG_SILENCE)
                if (balance.consecutiveMeMessagesWithoutReply >= 2) add(StageEvidence.UNANSWERED_STREAK)
                if (timing.themTrend == ReplyTrend.SLOWING_DOWN) add(StageEvidence.TIMING_SLOWING_DOWN)
            }
            val conf = if (isLongSilence && balance.consecutiveMeMessagesWithoutReply >= 2) 0.90 else 0.80
            return StageAssessment(ConversationStage.QUIET, conf, evidence)
        }

        if (hasAfterDate) {
            val evidence = buildList {
                add(StageEvidence.POST_DATE_LANGUAGE_PRESENT)
                if (exchanges >= 2) add(StageEvidence.BACK_AND_FORTH_EXCHANGE)
            }
            return StageAssessment(ConversationStage.AFTER_DATE, 0.85, evidence)
        }

        if (hasPlan) {
            val evidence = buildList {
                add(StageEvidence.PLAN_LANGUAGE_PRESENT)
                if (exchanges >= 2) add(StageEvidence.BACK_AND_FORTH_EXCHANGE)
            }
            return StageAssessment(ConversationStage.PLANNING, 0.85, evidence)
        }

        if (knownCount <= 4 || exchanges < 2) {
            return StageAssessment(
                stage = ConversationStage.NEW_MATCH,
                confidence = if (knownCount == 0) 0.50 else 0.80,
                evidence = listOf(StageEvidence.FEW_MESSAGES),
            )
        }

        val balanced = balance.meMessageShare in 0.30..0.70 && balance.meWordShare in 0.25..0.75
        if (knownCount >= 8 && exchanges >= 3 && balanced && timing.themTrend != ReplyTrend.SLOWING_DOWN) {
            return StageAssessment(
                stage = ConversationStage.READY_TO_ASK_OUT,
                confidence = 0.78,
                evidence = listOf(StageEvidence.BACK_AND_FORTH_EXCHANGE, StageEvidence.WARM_BALANCED_ENGAGEMENT),
            )
        }

        val evidence = buildList {
            add(StageEvidence.BACK_AND_FORTH_EXCHANGE)
            if (timing.themTrend == ReplyTrend.SLOWING_DOWN) add(StageEvidence.TIMING_SLOWING_DOWN)
        }
        return StageAssessment(ConversationStage.GETTING_TO_KNOW, 0.72, evidence)
    }

    private fun suggestNextSteps(
        balance: ConversationBalance,
        timing: ConversationTiming,
        stage: StageAssessment,
    ): List<NextStepSuggestion> = buildList {
        // 1. Always answer an open question from them first.
        if (balance.unansweredQuestionFromThem) {
            add(NextStepSuggestion(NextStep.ANSWER_THEIR_QUESTION, NextStepReason.THEIR_QUESTION_WAITING))
        }

        // 2. Stage-driven primary next steps.
        when (stage.stage) {
            ConversationStage.QUIET -> {
                if (balance.consecutiveMeMessagesWithoutReply >= 2) {
                    add(NextStepSuggestion(NextStep.GIVE_SPACE, NextStepReason.MULTIPLE_UNANSWERED_MESSAGES))
                } else {
                    add(
                        NextStepSuggestion(
                            step = NextStep.CHECK_IN_LATER,
                            reason = NextStepReason.CONVERSATION_WENT_QUIET,
                            suggestedDelay = Duration.ofHours(48),
                        ),
                    )
                }
            }
            ConversationStage.PLANNING -> {
                add(NextStepSuggestion(NextStep.CONFIRM_THE_PLAN, NextStepReason.PLAN_NEEDS_CONFIRMATION))
            }
            ConversationStage.AFTER_DATE -> {
                add(NextStepSuggestion(NextStep.SHARE_SOMETHING, NextStepReason.FOLLOW_UP_AFTER_DATE))
                if (balance.consecutiveMeMessagesWithoutReply < 2) {
                    add(NextStepSuggestion(NextStep.SUGGEST_A_DATE, NextStepReason.GOOD_MOMENTUM_FOR_DATE))
                }
            }
            ConversationStage.READY_TO_ASK_OUT -> {
                if (balance.consecutiveMeMessagesWithoutReply >= 2) {
                    add(NextStepSuggestion(NextStep.GIVE_SPACE, NextStepReason.MULTIPLE_UNANSWERED_MESSAGES))
                } else {
                    add(NextStepSuggestion(NextStep.SUGGEST_A_DATE, NextStepReason.GOOD_MOMENTUM_FOR_DATE))
                }
            }
            ConversationStage.NEW_MATCH -> {
                if (balance.consecutiveMeMessagesWithoutReply >= 2) {
                    add(NextStepSuggestion(NextStep.GIVE_SPACE, NextStepReason.MULTIPLE_UNANSWERED_MESSAGES))
                } else {
                    add(NextStepSuggestion(NextStep.ASK_A_QUESTION, NextStepReason.EARLY_WARM_UP))
                }
            }
            ConversationStage.GETTING_TO_KNOW -> {
                if (balance.consecutiveMeMessagesWithoutReply >= 2) {
                    add(NextStepSuggestion(NextStep.GIVE_SPACE, NextStepReason.MULTIPLE_UNANSWERED_MESSAGES))
                    add(
                        NextStepSuggestion(
                            step = NextStep.CHECK_IN_LATER,
                            reason = NextStepReason.CONVERSATION_WENT_QUIET,
                            suggestedDelay = Duration.ofHours(24),
                        ),
                    )
                } else if (balance.themQuestionCount >= 2 && balance.meQuestionCount == 0) {
                    add(NextStepSuggestion(NextStep.ASK_A_QUESTION, NextStepReason.LOW_QUESTION_BALANCE))
                } else if (balance.meQuestionCount >= 3 && balance.themQuestionCount == 0) {
                    add(NextStepSuggestion(NextStep.SHARE_SOMETHING, NextStepReason.HIGH_QUESTION_BALANCE))
                } else if (timing.themTrend == ReplyTrend.SLOWING_DOWN && balance.consecutiveMeMessagesWithoutReply >= 1) {
                    add(
                        NextStepSuggestion(
                            step = NextStep.CHECK_IN_LATER,
                            reason = NextStepReason.CONVERSATION_WENT_QUIET,
                            suggestedDelay = Duration.ofHours(24),
                        ),
                    )
                } else {
                    add(NextStepSuggestion(NextStep.SHARE_SOMETHING, NextStepReason.HIGH_QUESTION_BALANCE))
                    add(NextStepSuggestion(NextStep.ASK_A_QUESTION, NextStepReason.LOW_QUESTION_BALANCE))
                }
            }
        }
    }.distinctBy { it.step }

    private fun isQuestion(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        if ('?' in trimmed) return true
        if (QUESTION_SHORTHAND_REGEX.containsMatchIn(trimmed)) return true
        return trimmed.split(',', '.', '!', ';', '\n')
            .map { it.trim() }
            .any { clause -> clause.isNotEmpty() && IMPLICIT_QUESTION_REGEX.containsMatchIn(clause) }
    }

    private fun share(part: Int, total: Int): Double = if (total > 0) part.toDouble() / total else 0.0
}
