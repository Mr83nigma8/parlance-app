package app.parlance.feature.reply

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.Speaker
import app.parlance.core.replycheck.MessageSender
import app.parlance.core.replycheck.RecentMessage
import app.parlance.core.replycheck.ReplyChecker
import app.parlance.core.replycheck.ReplyTip
import app.parlance.core.replycheck.ReplyTipKind
import app.parlance.core.replycheck.TipSeverity

/** Test tags for on-device reply and draft tips (issue #188). */
object ReplyTipsTags {
    const val DRAFT_CARD = "reply_draft_check_card"
    const val DRAFT_INPUT = "reply_draft_check_input"
    const val DRAFT_PASTE = "reply_draft_check_paste"
    const val DRAFT_COPY = "reply_draft_check_copy"
    const val DRAFT_CLEAR = "reply_draft_check_clear"
    const val DRAFT_HIGHLIGHT = "reply_draft_check_highlight"
    const val DRAFT_TIPS = "reply_draft_check_tips"
    const val DRAFT_REWRITE = "reply_draft_rewrite"
    const val DRAFT_PROBLEM = "reply_draft_problem"

    fun useRewrite(index: Int): String = "reply_draft_use_rewrite_$index"

    fun draftTipDismiss(kind: ReplyTipKind): String = "reply_draft_tip_dismiss_${kind.name}"
    fun suggestionTips(index: Int): String = "reply_suggestion_tips_$index"
    fun suggestionTipDismiss(index: Int, kind: ReplyTipKind): String =
        "reply_suggestion_${index}_tip_dismiss_${kind.name}"
}

/**
 * Pure bridge from `:feature:reply` chat bubbles into `:core:replycheck`.
 * Skips any message whose sender is still unknown (`speaker == null`). Everything runs locally.
 */
internal object ReplyTipsBridge {

    fun recentMessagesFrom(messages: List<ChatBubble>): List<RecentMessage> =
        messages.mapNotNull { bubble ->
            val sender = when (bubble.speaker) {
                Speaker.ME -> MessageSender.ME
                Speaker.THEM -> MessageSender.THEM
                null -> return@mapNotNull null
            }
            RecentMessage(sender = sender, text = bubble.text)
        }

    fun checkText(text: String, messages: List<ChatBubble>): List<ReplyTip> {
        if (text.isBlank()) return emptyList()
        return ReplyChecker.check(
            draft = text,
            recentMessages = recentMessagesFrom(messages),
        )
    }
}

/** Highlights every active tip's character span inside [text] without altering the text itself. */
@Composable
internal fun buildHighlightedReplyText(
    text: String,
    tips: List<ReplyTip>,
): AnnotatedString {
    val cautionBg = MaterialTheme.colorScheme.errorContainer
    val cautionFg = MaterialTheme.colorScheme.onErrorContainer
    val infoBg = MaterialTheme.colorScheme.tertiaryContainer
    val infoFg = MaterialTheme.colorScheme.onTertiaryContainer

    return buildAnnotatedString {
        append(text)
        for (tip in tips) {
            val style = if (tip.severity == TipSeverity.CAUTION) {
                SpanStyle(background = cautionBg, color = cautionFg, fontWeight = FontWeight.SemiBold)
            } else {
                SpanStyle(background = infoBg, color = infoFg, fontWeight = FontWeight.SemiBold)
            }
            for (span in tip.spans) {
                val start = span.start.coerceIn(0, text.length)
                val end = span.endExclusive.coerceIn(start, text.length)
                if (end > start) {
                    addStyle(style, start, end)
                }
            }
        }
    }
}

/**
 * Advisory tips shown beneath one reply suggestion only when `:core:replycheck` flags something.
 * Never blocks copying and never rewrites the suggestion.
 */
@Composable
internal fun SuggestionTipsSection(
    suggestionIndex: Int,
    tips: List<ReplyTip>,
    onDismiss: (ReplyTipKind) -> Unit,
) {
    if (tips.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ReplyTipsTags.suggestionTips(suggestionIndex)),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tips.forEach { tip ->
            TipBannerRow(
                tip = tip,
                dismissTag = ReplyTipsTags.suggestionTipDismiss(suggestionIndex, tip.kind),
                onDismiss = { onDismiss(tip.kind) },
            )
        }
    }
}

/**
 * "Check my own message" card shown under reply ideas (issue #188).
 * Runs `:core:replycheck` locally as the owner types. The draft is never saved, and goes to Gemini
 * only when he taps Rewrite with Gemini.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckMyOwnMessageCard(
    draftText: String,
    tips: List<ReplyTip>,
    copied: Boolean,
    onDraftChange: (String) -> Unit,
    onPaste: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit,
    onDismissTip: (ReplyTipKind) -> Unit,
    canRewrite: Boolean,
    rewriting: Boolean,
    rewrites: List<ReplySuggestion>,
    problem: String?,
    onRewrite: () -> Unit,
    onUseRewrite: (Int) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ReplyTipsTags.DRAFT_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.reply_check_own_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.reply_check_own_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = draftText,
                onValueChange = onDraftChange,
                placeholder = { Text(stringResource(R.string.reply_check_own_hint)) },
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ReplyTipsTags.DRAFT_INPUT),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPaste,
                    modifier = Modifier.testTag(ReplyTipsTags.DRAFT_PASTE),
                ) {
                    Text(stringResource(R.string.reply_paste))
                }
                if (draftText.isNotBlank()) {
                    Button(
                        onClick = onCopy,
                        modifier = Modifier.testTag(ReplyTipsTags.DRAFT_COPY),
                    ) {
                        Text(stringResource(if (copied) R.string.reply_copied else R.string.reply_copy))
                    }
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag(ReplyTipsTags.DRAFT_CLEAR),
                    ) {
                        Text(stringResource(R.string.reply_clear))
                    }
                }
                if (draftText.isNotBlank()) {
                    OutlinedButton(
                        onClick = onRewrite,
                        enabled = canRewrite,
                        modifier = Modifier.testTag(ReplyTipsTags.DRAFT_REWRITE),
                    ) {
                        Text(stringResource(if (rewriting) R.string.reply_rewriting else R.string.reply_rewrite))
                    }
                }
            }
            if (problem != null) {
                Text(
                    text = problem,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(ReplyTipsTags.DRAFT_PROBLEM).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            rewrites.forEachIndexed { index, rewrite ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = rewrite.text, style = MaterialTheme.typography.bodyLarge)
                        rewrite.why?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { onUseRewrite(index) },
                            modifier = Modifier.testTag(ReplyTipsTags.useRewrite(index)),
                        ) {
                            Text(stringResource(R.string.reply_use_rewrite))
                        }
                    }
                }
            }

            if (tips.isNotEmpty()) {
                val highlighted = buildHighlightedReplyText(draftText, tips)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ReplyTipsTags.DRAFT_HIGHLIGHT),
                ) {
                    Text(
                        text = highlighted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ReplyTipsTags.DRAFT_TIPS),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tips.forEach { tip ->
                        TipBannerRow(
                            tip = tip,
                            dismissTag = ReplyTipsTags.draftTipDismiss(tip.kind),
                            onDismiss = { onDismissTip(tip.kind) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TipBannerRow(
    tip: ReplyTip,
    dismissTag: String,
    onDismiss: () -> Unit,
) {
    val label = stringResource(
        if (tip.severity == TipSeverity.CAUTION) {
            R.string.reply_tip_caution
        } else {
            R.string.reply_tip_info
        },
    )
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "$label: ${tip.explanation}",
                style = MaterialTheme.typography.bodySmall,
                color = if (tip.severity == TipSeverity.CAUTION) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(dismissTag),
            ) {
                Text(stringResource(R.string.reply_tip_dismiss))
            }
        }
    }
}
