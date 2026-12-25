package app.parlance.feature.chatcheck

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.ConversationStage
import app.parlance.core.momentum.NextStep
import app.parlance.core.momentum.ReplyTrend
import app.parlance.core.shield.Severity
import app.parlance.core.shield.ShieldFinding

internal fun LazyListScope.resultsFor(state: ChatCheckState) {
    val check = state.result
    item {
        Column(
            modifier = Modifier.fillMaxWidth().testTag("check_summary").semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Heading(stringResource(R.string.chat_check_title_flags))
            when {
                state.checkFailed -> Text(stringResource(R.string.chat_check_failed), color = MaterialTheme.colorScheme.error)
                state.lines.isEmpty() -> Hint(stringResource(R.string.chat_check_empty))
                check == null -> Hint(stringResource(R.string.chat_check_pending))
                else -> {
                    if (check.protectMoneyOrCodes) {
                        Text(
                            stringResource(R.string.chat_check_protect),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (check.momentum.balance.unknownMessageCount > 0) Hint(stringResource(R.string.chat_check_excluded))
                    if (check.findings.isEmpty()) Text(stringResource(R.string.chat_check_no_flags))
                }
            }
        }
    }
    if (check == null) return
    itemsIndexed(check.findings) { position, finding ->
        FindingCard(position, finding, state.lines[finding.messageIndex].message)
    }
    item { WhatNow(check) }
}

@Composable
private fun FindingCard(position: Int, finding: ShieldFinding, message: ChatMessage) {
    val level = when (finding.severity) {
        Severity.WARNING -> R.string.chat_check_warning
        Severity.CAUTION -> R.string.chat_check_caution
        Severity.INFO -> R.string.chat_check_info
    }
    OutlinedCard(Modifier.fillMaxWidth().testTag("check_finding_$position")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(level),
                style = MaterialTheme.typography.labelLarge,
                color = if (finding.severity == Severity.WARNING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Text(finding.explanation, style = MaterialTheme.typography.bodyLarge)
            Hint(messageLabel(finding.messageIndex, message.sender))
            Text(message.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun WhatNow(check: ChatCheck) {
    val report = check.momentum
    val balance = report.balance
    Column(Modifier.fillMaxWidth().testTag("check_next"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading(stringResource(R.string.chat_check_next))
        Text(stringResource(R.string.chat_check_balance, balance.meMessageCount, balance.themMessageCount, balance.unknownMessageCount))
        if (balance.meMessageCount + balance.themMessageCount == 0) {
            Hint(stringResource(R.string.chat_check_need_senders))
            return@Column
        }
        Text(stringResource(R.string.chat_check_questions, balance.meQuestionCount, balance.themQuestionCount))
        Text(stringResource(R.string.chat_check_stage, stringResource(report.stage.stage.label())))
        val trend = when (report.timing.themTrend) {
            ReplyTrend.SPEEDING_UP -> R.string.chat_check_faster
            ReplyTrend.SLOWING_DOWN -> R.string.chat_check_slower
            ReplyTrend.STEADY -> R.string.chat_check_steady
            ReplyTrend.INSUFFICIENT_DATA -> null
        }
        if (trend != null) Text(stringResource(trend))
        if (check.findings.any { it.severity != Severity.INFO }) {
            Text(stringResource(R.string.chat_check_pause), color = MaterialTheme.colorScheme.error)
        }
        // Keep the engine's first suggestion and tentative explanation. Never run a delay timer.
        report.nextSteps.firstOrNull()?.let { suggestion ->
            Text(
                stringResource(check.labelOf(suggestion.step)),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Hint(suggestion.reason.explanation)
        }
    }
}

@StringRes
private fun ConversationStage.label() = when (this) {
    ConversationStage.NEW_MATCH -> R.string.chat_check_new
    ConversationStage.GETTING_TO_KNOW -> R.string.chat_check_getting_to_know
    ConversationStage.READY_TO_ASK_OUT -> R.string.chat_check_ready
    ConversationStage.PLANNING -> R.string.chat_check_planning
    ConversationStage.AFTER_DATE -> R.string.chat_check_after_date
    ConversationStage.QUIET -> R.string.chat_check_quiet
}

/** Answering isn't the advice when what they asked for is money or a code. */
@StringRes
internal fun ChatCheck.labelOf(step: NextStep): Int =
    if (protectMoneyOrCodes && step == NextStep.ANSWER_THEIR_QUESTION) R.string.chat_check_decline else step.label()

@StringRes
private fun NextStep.label() = when (this) {
    NextStep.ANSWER_THEIR_QUESTION -> R.string.chat_check_answer
    NextStep.ASK_A_QUESTION -> R.string.chat_check_ask
    NextStep.SHARE_SOMETHING -> R.string.chat_check_share
    NextStep.SUGGEST_A_DATE -> R.string.chat_check_suggest_date
    NextStep.CONFIRM_THE_PLAN -> R.string.chat_check_confirm
    NextStep.GIVE_SPACE -> R.string.chat_check_space
    NextStep.CHECK_IN_LATER -> R.string.chat_check_later
}
