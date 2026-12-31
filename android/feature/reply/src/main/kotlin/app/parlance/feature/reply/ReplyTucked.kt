package app.parlance.feature.reply

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.Writer
import app.parlance.core.gateway.takesSpice

/**
 * The chat or profile Parlance just read, folded down to who it's with and the last thing said, so the
 * ideas are at the top of the cover screen (owner-delegated, 2026-12-28). **Show all** opens everything.
 */
@Composable
internal fun ChatCard(state: ReplyUiState, onShowAll: () -> Unit) {
    val isProfile = state.messages.isEmpty()
    OutlinedCard(
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CHAT_CARD),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onShowAll).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.theirName ?: stringResource(if (isProfile) R.string.reply_card_profile else R.string.reply_card_chat),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val size = if (isProfile) {
                        pluralStringResource(R.plurals.reply_card_details, state.profile.size, state.profile.size)
                    } else {
                        pluralStringResource(R.plurals.reply_card_messages, state.messages.size, state.messages.size)
                    }
                    Text(
                        text = listOfNotNull(state.place, size).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                TextButton(onClick = onShowAll, modifier = Modifier.testTag(ReplyScreenTags.SHOW_ALL)) {
                    Text(stringResource(R.string.reply_show_all))
                }
            }
            val last = state.messages.lastOrNull()
            val preview = when {
                last != null -> stringResource(
                    when (last.speaker) {
                        Speaker.ME -> R.string.reply_card_you_wrote
                        Speaker.THEM -> R.string.reply_card_they_wrote
                        null -> R.string.reply_card_last
                    },
                    last.text,
                )
                else -> state.profile.take(PROFILE_LINES).joinToString(" · ")
            }
            Text(
                text = preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}

private const val PROFILE_LINES = 3

private enum class StylePart { GOAL, TONE, SPICE, WRITER }

/**
 * Goal, tone, spice and, once there's a choice, who writes, all on one line, each opening its own choices,
 * instead of long lists. Changing
 * one marks the ideas as out of date, with **Refresh ideas** right below.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StyleBar(
    state: ReplyUiState,
    onGoalChange: (ReplyGoal) -> Unit,
    onToneChange: (ReplyTone) -> Unit,
    onCustomToneChange: (String) -> Unit,
    onSpiceChange: (ReplySpice) -> Unit,
    onWriterChange: (Writer) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<StylePart?>(null) }
    Column(modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.STYLE_BAR), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun pill(part: StylePart, text: String) = FilterChip(
                selected = open == part,
                onClick = { open = if (open == part) null else part },
                label = { Text("$text ▾") },
                modifier = Modifier.testTag(ReplyScreenTags.stylePill(part.name)),
            )
            pill(StylePart.GOAL, stringResource(state.goal.labelRes()))
            pill(StylePart.TONE, stringResource(state.tone.labelRes()))
            if (state.goal.takesSpice) {
                pill(StylePart.SPICE, stringResource(R.string.reply_style_spice, stringResource(state.spice.labelRes())))
            }
            if (state.canChooseWriter) pill(StylePart.WRITER, state.writer.displayName())
        }
        if (state.sameAsLastTime) {
            Text(
                text = stringResource(R.string.reply_same_as_last_time, state.place.orEmpty()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (open) {
            StylePart.GOAL -> ChoiceGroup(R.string.reply_goal_title, ReplyGoal.entries, state.goal, { it.labelRes() }, { onGoalChange(it); open = null })
            StylePart.TONE -> ChoiceGroup(
                R.string.reply_tone_title,
                ReplyTone.entries,
                state.tone,
                { it.labelRes() },
                {
                    onToneChange(it)
                    if (it != ReplyTone.CUSTOM) open = null
                },
            )
            StylePart.SPICE -> if (state.goal.takesSpice) Spice(state, onSpiceChange)
            StylePart.WRITER -> if (state.canChooseWriter) WriterChoices(state.writer) { onWriterChange(it); open = null }
            null -> Unit
        }
        if (state.tone == ReplyTone.CUSTOM) CustomTone(state.customTone, onCustomToneChange)
    }
}

/** The tone in his own words. */
@Composable
internal fun CustomTone(text: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.reply_tone_custom_label)) },
        placeholder = { Text(stringResource(R.string.reply_tone_custom_hint)) },
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CUSTOM_TONE),
    )
}
