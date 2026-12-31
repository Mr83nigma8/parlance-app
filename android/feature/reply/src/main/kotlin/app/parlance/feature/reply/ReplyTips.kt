package app.parlance.feature.reply

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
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
import app.parlance.core.gateway.ChatGptProblem
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.RewriteKind
import app.parlance.core.gateway.RewriteTurn
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.Writer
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

    fun rewrite(index: Int): String = "reply_draft_rewrite_$index"

    fun copyRewrite(index: Int): String = "reply_draft_copy_rewrite_$index"

    fun rewriteGoBack(index: Int): String = "reply_draft_rewrite_go_back_$index"

    fun rewriteTurn(turn: RewriteTurn): String = "reply_draft_turn_${turn.name}"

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
 * His own message, or just an idea for one (issue #188; made to use the profile on the owner's request,
 * 2026-12-30). Runs `:core:replycheck` locally as he types. What he types is never saved, and goes to
 * [writer] only when he taps Rewrite or a way it should go. [onCopyAndGoBack] is null when there's no chat
 * to go back to. [insteadOf]: ChatGPT couldn't, so Gemini did the [rewrites].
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
    copiedRewrite: Int?,
    problem: String?,
    writer: Writer,
    insteadOf: ChatGptProblem?,
    onOpenSettings: () -> Unit,
    onRewrite: (RewriteTurn?) -> Unit,
    onUseRewrite: (Int) -> Unit,
    onCopyRewrite: (Int, String) -> Unit,
    onCopyAndGoBack: ((Int, String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // The keyboard goes when he taps Rewrite, and what comes back is brought into view.
    val results = remember { BringIntoViewRequester() }
    LaunchedEffect(rewriting, rewrites, problem) {
        if (rewriting || rewrites.isNotEmpty() || problem != null) {
            withFrameNanos {}
            results.bringIntoView()
        }
    }
    Card(
        modifier = modifier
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
                text = stringResource(R.string.reply_check_own_note, writer.displayName()),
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
            if (draftText.isNotBlank() && rewrites.isEmpty()) {
                val label = when {
                    rewriting -> R.string.reply_rewriting
                    writer == Writer.CHATGPT -> R.string.reply_rewrite_chatgpt
                    else -> R.string.reply_rewrite
                }
                AskForRewrites(label, canRewrite, onRewrite)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onPaste,
                    modifier = Modifier.testTag(ReplyTipsTags.DRAFT_PASTE),
                ) {
                    Text(stringResource(R.string.reply_paste))
                }
                if (draftText.isNotBlank()) {
                    TextButton(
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
            }
            Column(modifier = Modifier.fillMaxWidth().bringIntoViewRequester(results), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (rewriting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (problem != null) {
                    Text(
                        text = problem,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag(ReplyTipsTags.DRAFT_PROBLEM).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (insteadOf != null) GeminiInstead(insteadOf, onOpenSettings)
                rewrites.forEachIndexed { index, rewrite ->
                    RewriteCard(
                        index = index,
                        rewrite = rewrite,
                        copied = copiedRewrite == index,
                        onEdit = { onUseRewrite(index) },
                        onCopy = { onCopyRewrite(index, rewrite.text) },
                        onCopyAndGoBack = onCopyAndGoBack?.let { back -> { back(index, rewrite.text) } },
                    )
                }
            }
            // Under the rewrites, where he is once he has read them.
            if (rewrites.isNotEmpty()) AskForRewrites(R.string.reply_rewrite_again, canRewrite, onRewrite)
            if (draftText.isNotBlank() && rewrites.isEmpty() && !rewriting) {
                Text(
                    text = stringResource(R.string.reply_check_own_private, writer.displayName()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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

/** Asks for rewrites, or for different ones, and which way they should go. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskForRewrites(@StringRes label: Int, canRewrite: Boolean, onRewrite: (RewriteTurn?) -> Unit) {
    Button(
        onClick = { onRewrite(null) },
        enabled = canRewrite,
        modifier = Modifier.fillMaxWidth().testTag(ReplyTipsTags.DRAFT_REWRITE),
    ) {
        Text(stringResource(label))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (turn in RewriteTurn.entries) {
            AssistChip(
                onClick = { onRewrite(turn) },
                enabled = canRewrite,
                label = { Text(stringResource(turn.label())) },
                modifier = Modifier.testTag(ReplyTipsTags.rewriteTurn(turn)),
            )
        }
    }
}

@StringRes
private fun RewriteTurn.label(): Int = when (this) {
    RewriteTurn.SHORTER -> R.string.reply_turn_shorter
    RewriteTurn.FUNNIER -> R.string.reply_turn_funnier
    RewriteTurn.FLIRTIER -> R.string.reply_turn_flirtier
    RewriteTurn.DEEPER -> R.string.reply_turn_deeper
}

@StringRes
private fun RewriteKind.label(): Int = when (this) {
    RewriteKind.YOURS -> R.string.reply_kind_yours
    RewriteKind.THEM -> R.string.reply_kind_them
    RewriteKind.FRESH -> R.string.reply_kind_fresh
}

/** One rewrite: what it does with his words, the message, what it's built on, and one tap to take it back to the chat. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RewriteCard(
    index: Int,
    rewrite: ReplySuggestion,
    copied: Boolean,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onCopyAndGoBack: (() -> Unit)?,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth().testTag(ReplyTipsTags.rewrite(index))) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rewrite.kind?.let {
                Text(
                    text = stringResource(it.label()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(text = rewrite.text, style = MaterialTheme.typography.bodyLarge)
            rewrite.why?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                val copyText = stringResource(if (copied) R.string.reply_copied else R.string.reply_copy)
                if (onCopyAndGoBack != null) {
                    Button(onClick = onCopyAndGoBack, modifier = Modifier.testTag(ReplyTipsTags.rewriteGoBack(index))) {
                        Text(stringResource(R.string.reply_copy_and_go_back))
                    }
                    TextButton(onClick = onCopy, modifier = Modifier.testTag(ReplyTipsTags.copyRewrite(index))) { Text(copyText) }
                } else {
                    Button(onClick = onCopy, modifier = Modifier.testTag(ReplyTipsTags.copyRewrite(index))) { Text(copyText) }
                }
                TextButton(onClick = onEdit, modifier = Modifier.testTag(ReplyTipsTags.useRewrite(index))) {
                    Text(stringResource(R.string.reply_use_rewrite))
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
