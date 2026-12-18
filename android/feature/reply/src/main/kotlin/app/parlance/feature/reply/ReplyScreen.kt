package app.parlance.feature.reply

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.core.common.CaptureMethod
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.Speaker
import app.parlance.feature.keyboard.KeyboardReadiness
import app.parlance.feature.keyboard.openKeyboardList

/** Test tags for the reply screen's controls, used by UI tests here and in the app. */
object ReplyScreenTags {
    const val CONVERSATION = "reply_conversation"
    const val PASTE = "reply_paste"
    const val CLEAR = "reply_clear"
    const val NAMES = "reply_names"
    const val GET_IDEAS = "reply_get_ideas"
    const val PROBLEM = "reply_problem"

    /** The gear in the top bar. */
    const val SETTINGS = "reply_settings"

    /** Shown under problems that Settings can fix, such as a missing key. */
    const val OPEN_SETTINGS = "reply_open_settings"

    /** The single scrolling column on narrow windows, such as the Galaxy Z Fold8's cover screen. */
    const val ONE_PANE = "reply_one_pane"

    /** The first pane on wide windows, such as the inner screen: the conversation, goal and tone. */
    const val INPUT_PANE = "reply_input_pane"

    /** The second pane on wide windows: the suggestions. */
    const val SUGGESTIONS_PANE = "reply_suggestions_pane"

    /** What the suggestions pane says before the first request. */
    const val SUGGESTIONS_HINT = "reply_suggestions_hint"

    /** Says the chat was read from the screen and that Me and Them are guesses. */
    const val CAPTURE_NOTE = "reply_capture_note"

    /** Under that note: read one screenshot instead, when screen reading got the chat wrong. */
    const val READ_SCREENSHOT = "reply_read_screenshot"

    fun message(index: Int): String = "reply_message_$index"

    fun suggestion(index: Int): String = "reply_suggestion_$index"

    fun copy(index: Int): String = "reply_copy_$index"

    fun useWithKeyboard(index: Int): String = "reply_keyboard_$index"

    /** What to do next, under the suggestion handed to Parlance Keyboard. */
    const val KEYBOARD_GUIDE = "reply_keyboard_guide"

    /** Opens the phone's keyboard list, when Parlance Keyboard isn't turned on yet. */
    const val OPEN_KEYBOARD_LIST = "reply_open_keyboard_list"

    /** Opens Settings to choose the main keyboard, when none is chosen yet. */
    const val CHOOSE_MAIN_KEYBOARD = "reply_choose_main_keyboard"

    fun why(index: Int): String = "reply_why_$index"
}

/**
 * The reply screen: paste or share a conversation, say who sent each message, pick a goal and a
 * tone, then copy one of the suggested replies or insert it with Parlance Keyboard. Parlance never
 * sends anything itself. Suggestions come from Gemini with the owner's key, which is set in Settings.
 *
 * Narrow windows, such as the Galaxy Z Fold8's cover screen, show one column. Wide windows, such
 * as the inner screen, show the conversation, goal and tone in one pane and the suggestions in
 * another. Folding or unfolding switches the layout and keeps everything on the screen.
 *
 * A chat read from the screen with Parlance's bubble arrives with a note that Me and Them are
 * guesses. [onReadScreenshotInstead], when given, offers to read one screenshot of it instead.
 */
@Composable
fun ReplyScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onReadScreenshotInstead: (() -> Unit)? = null,
    viewModel: ReplyViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val clipLabel = stringResource(R.string.reply_clip_label)
    // Back from the phone's keyboard list or from Settings: check Parlance Keyboard again.
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed()
        onPauseOrDispose {}
    }
    ReplyContent(
        state = viewModel.state,
        onBack = onBack,
        onOpenSettings = onOpenSettings,
        onClear = viewModel::onClear,
        onConversationChange = viewModel::onConversationChange,
        onNamesChange = viewModel::onNamesChange,
        onPaste = { readClipboardText(context)?.let(viewModel::onPaste) },
        onSwitchSpeaker = viewModel::onSwitchSpeaker,
        onGoalChange = viewModel::onGoalChange,
        onToneChange = viewModel::onToneChange,
        onGetReplies = viewModel::onGetReplies,
        onCopy = { index, text ->
            copyToClipboard(context, clipLabel, text)
            viewModel.onCopied(index)
        },
        onUseWithKeyboard = viewModel::onUseWithKeyboard,
        onOpenKeyboardList = { openKeyboardList(context) },
        onReadScreenshotInstead = onReadScreenshotInstead,
        paneLayout = currentPaneLayout(),
        modifier = modifier,
    )
}

@Composable
private fun ReplyContent(
    state: ReplyUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onClear: () -> Unit,
    onConversationChange: (String) -> Unit,
    onNamesChange: (String) -> Unit,
    onPaste: () -> Unit,
    onSwitchSpeaker: (Int) -> Unit,
    onGoalChange: (ReplyGoal) -> Unit,
    onToneChange: (ReplyTone) -> Unit,
    onGetReplies: () -> Unit,
    onCopy: (index: Int, text: String) -> Unit,
    onUseWithKeyboard: (Int) -> Unit,
    onOpenKeyboardList: () -> Unit,
    onReadScreenshotInstead: (() -> Unit)?,
    paneLayout: PaneLayout,
    modifier: Modifier = Modifier,
) {
    // Safe drawing includes the on-screen keyboard, so the panes end above it and the focused
    // conversation field scrolls into view above the keyboard, on the cover and inner screens.
    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(canClear = state.canClear, onBack = onBack, onOpenSettings = onOpenSettings, onClear = onClear)
        AdaptivePanes(
            paneLayout = paneLayout,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onePaneModifier = Modifier.testTag(ReplyScreenTags.ONE_PANE),
            firstPaneModifier = Modifier.testTag(ReplyScreenTags.INPUT_PANE),
            secondPaneModifier = Modifier.testTag(ReplyScreenTags.SUGGESTIONS_PANE),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            spacing = 16.dp,
            first = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    state.capturedBy?.let { method -> CaptureNote(method, onReadScreenshotInstead) }
                    ConversationInput(text = state.conversationText, onChange = onConversationChange, onPaste = onPaste)
                    NamesInput(text = state.namesText, onChange = onNamesChange)
                    if (state.messages.isNotEmpty()) {
                        MessageList(state.messages, state.leftOutMessages, onSwitchSpeaker)
                    }
                    ChoiceGroup(R.string.reply_goal_title, ReplyGoal.entries, state.goal, { it.labelRes() }, onGoalChange)
                    ChoiceGroup(R.string.reply_tone_title, ReplyTone.entries, state.tone, { it.labelRes() }, onToneChange)
                    Text(
                        text = stringResource(R.string.reply_choices_are_placeholders),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onGetReplies,
                        enabled = state.canAsk,
                        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.GET_IDEAS),
                    ) {
                        Text(stringResource(R.string.reply_get_ideas))
                    }
                }
            },
            second = {
                Results(
                    state = state,
                    showEmptyHint = paneLayout == PaneLayout.TWO_PANE,
                    onOpenSettings = onOpenSettings,
                    onCopy = onCopy,
                    onUseWithKeyboard = onUseWithKeyboard,
                    onOpenKeyboardList = onOpenKeyboardList,
                )
            },
        )
    }
}

@Composable
private fun TopBar(canClear: Boolean, onBack: () -> Unit, onOpenSettings: () -> Unit, onClear: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painter = painterResource(R.drawable.reply_ic_back),
                contentDescription = stringResource(R.string.reply_back),
            )
        }
        Text(
            text = stringResource(R.string.reply_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onClear, enabled = canClear, modifier = Modifier.testTag(ReplyScreenTags.CLEAR)) {
            Text(stringResource(R.string.reply_clear))
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.testTag(ReplyScreenTags.SETTINGS)) {
            Icon(
                painter = painterResource(R.drawable.reply_ic_settings),
                contentDescription = stringResource(R.string.reply_settings),
            )
        }
    }
}

/** The chat came from the screen: say how, that senders are guesses, and offer a screenshot instead. */
@Composable
private fun CaptureNote(method: CaptureMethod, onReadScreenshotInstead: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CAPTURE_NOTE),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                when (method) {
                    CaptureMethod.SCREEN_READING -> R.string.reply_capture_screen
                    CaptureMethod.SCREENSHOT -> R.string.reply_capture_screenshot
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (method == CaptureMethod.SCREEN_READING && onReadScreenshotInstead != null) {
            OutlinedButton(onClick = onReadScreenshotInstead, modifier = Modifier.testTag(ReplyScreenTags.READ_SCREENSHOT)) {
                Text(stringResource(R.string.reply_capture_read_screenshot))
            }
        }
    }
}

@Composable
private fun ConversationInput(text: String, onChange: (String) -> Unit, onPaste: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.reply_conversation_hint), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = text,
            onValueChange = onChange,
            label = { Text(stringResource(R.string.reply_conversation_label)) },
            placeholder = { Text(stringResource(R.string.reply_conversation_placeholder)) },
            minLines = 4,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CONVERSATION),
        )
        OutlinedButton(onClick = onPaste, modifier = Modifier.testTag(ReplyScreenTags.PASTE)) {
            Text(stringResource(R.string.reply_paste))
        }
    }
}

/** Names to hide from Gemini. Optional; kept in memory only, like the conversation. */
@Composable
private fun NamesInput(text: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.reply_names_label)) },
        supportingText = { Text(stringResource(R.string.reply_names_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.NAMES),
    )
}

@Composable
private fun MessageList(messages: List<PastedMessage>, leftOutMessages: Int, onSwitchSpeaker: (Int) -> Unit) {
    val switchLabel = stringResource(R.string.reply_switch_speaker)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.reply_messages_title), style = MaterialTheme.typography.titleMedium)
        messages.forEachIndexed { index, message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = switchLabel) { onSwitchSpeaker(index) }
                    .testTag(ReplyScreenTags.message(index))
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpeakerTag(message.speaker)
                Text(
                    text = message.text,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (leftOutMessages > 0) {
            Text(
                text = pluralStringResource(R.plurals.reply_left_out, leftOutMessages, leftOutMessages),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SpeakerTag(speaker: Speaker) {
    val isMe = speaker == Speaker.ME
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
        contentColor = if (isMe) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
    ) {
        Text(
            text = stringResource(if (isMe) R.string.reply_speaker_me else R.string.reply_speaker_them),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceGroup(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(stringResource(label(option))) },
                )
            }
        }
    }
}

@Composable
private fun Results(
    state: ReplyUiState,
    showEmptyHint: Boolean,
    onOpenSettings: () -> Unit,
    onCopy: (Int, String) -> Unit,
    onUseWithKeyboard: (Int) -> Unit,
    onOpenKeyboardList: () -> Unit,
) {
    val outcome = state.outcome
    when {
        state.isLoading -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
            Text(stringResource(R.string.reply_loading))
        }

        outcome is ReplyOutcome.Suggestions -> SuggestionList(
            suggestions = outcome.suggestions,
            copiedIndex = state.copiedIndex,
            savedForKeyboardIndex = state.savedForKeyboardIndex,
            keyboardReadiness = state.keyboardReadiness,
            onCopy = onCopy,
            onUseWithKeyboard = onUseWithKeyboard,
            onOpenKeyboardList = onOpenKeyboardList,
            onOpenSettings = onOpenSettings,
        )

        outcome != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = problemText(outcome),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(ReplyScreenTags.PROBLEM),
            )
            if (outcome.settingsCanFix()) {
                OutlinedButton(onClick = onOpenSettings, modifier = Modifier.testTag(ReplyScreenTags.OPEN_SETTINGS)) {
                    Text(stringResource(R.string.reply_open_settings))
                }
            }
        }

        // In two panes, the suggestions pane says what it's for until the first request.
        showEmptyHint -> Text(
            text = stringResource(R.string.reply_suggestions_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(ReplyScreenTags.SUGGESTIONS_HINT),
        )
    }
}

/** What went wrong, in plain words. */
@Composable
private fun problemText(outcome: ReplyOutcome): String = when (outcome) {
    ReplyOutcome.NoKey -> stringResource(R.string.reply_problem_no_key)
    ReplyOutcome.KeyUnreadable -> stringResource(R.string.reply_problem_key_unreadable)
    ReplyOutcome.KeyRejected -> stringResource(R.string.reply_problem_key_rejected)
    is ReplyOutcome.DailyLimitReached ->
        pluralStringResource(R.plurals.reply_problem_daily_limit, outcome.limit, outcome.limit)
    ReplyOutcome.QuotaExhausted -> stringResource(R.string.reply_problem_quota)
    ReplyOutcome.NoConnection -> stringResource(R.string.reply_problem_no_connection)
    ReplyOutcome.NeedsUpdate -> stringResource(R.string.reply_problem_needs_update)
    ReplyOutcome.Blocked -> stringResource(R.string.reply_problem_blocked)
    ReplyOutcome.Unavailable -> stringResource(R.string.reply_problem_unavailable)
    // Suggestions aren't a problem; Results shows them instead.
    is ReplyOutcome.Suggestions -> ""
}

/** Problems the owner fixes in Settings: the key, or the daily limit. */
private fun ReplyOutcome.settingsCanFix(): Boolean = when (this) {
    ReplyOutcome.NoKey, ReplyOutcome.KeyUnreadable, ReplyOutcome.KeyRejected, is ReplyOutcome.DailyLimitReached -> true
    else -> false
}

@Composable
private fun SuggestionList(
    suggestions: List<ReplySuggestion>,
    copiedIndex: Int?,
    savedForKeyboardIndex: Int?,
    keyboardReadiness: KeyboardReadiness,
    onCopy: (Int, String) -> Unit,
    onUseWithKeyboard: (Int) -> Unit,
    onOpenKeyboardList: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        suggestions.forEachIndexed { index, suggestion ->
            SuggestionCard(
                index = index,
                suggestion = suggestion,
                copied = copiedIndex == index,
                savedForKeyboard = savedForKeyboardIndex == index,
                keyboardReadiness = keyboardReadiness,
                onCopy = { onCopy(index, suggestion.text) },
                onUseWithKeyboard = { onUseWithKeyboard(index) },
                onOpenKeyboardList = onOpenKeyboardList,
                onOpenSettings = onOpenSettings,
            )
        }
        Text(
            text = stringResource(R.string.reply_never_sends),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SuggestionCard(
    index: Int,
    suggestion: ReplySuggestion,
    copied: Boolean,
    savedForKeyboard: Boolean,
    keyboardReadiness: KeyboardReadiness,
    onCopy: () -> Unit,
    onUseWithKeyboard: () -> Unit,
    onOpenKeyboardList: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var showWhy by remember(suggestion) { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.suggestion(index))) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(suggestion.text, style = MaterialTheme.typography.bodyLarge)
            val why = suggestion.why
            if (why != null) {
                TextButton(onClick = { showWhy = !showWhy }, modifier = Modifier.testTag(ReplyScreenTags.why(index))) {
                    Text(stringResource(if (showWhy) R.string.reply_why_hide else R.string.reply_why_show))
                }
                if (showWhy) {
                    Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Button(onClick = onCopy, modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.copy(index))) {
                Text(stringResource(if (copied) R.string.reply_copied else R.string.reply_copy))
            }
            OutlinedButton(
                onClick = onUseWithKeyboard,
                modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.useWithKeyboard(index)),
            ) {
                Text(stringResource(if (savedForKeyboard) R.string.reply_keyboard_ready else R.string.reply_use_with_keyboard))
            }
            if (savedForKeyboard) {
                KeyboardGuide(keyboardReadiness, onOpenKeyboardList, onOpenSettings)
            }
        }
    }
}

/**
 * What to do next with the reply handed to Parlance Keyboard: how to insert it, or first how to
 * turn the keyboard on (steps checked against Samsung's One UI, issue #27), or a tip to choose the
 * main keyboard it switches back to.
 */
@Composable
private fun KeyboardGuide(readiness: KeyboardReadiness, onOpenKeyboardList: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.KEYBOARD_GUIDE),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (readiness == KeyboardReadiness.TURNED_OFF) {
            Text(stringResource(R.string.reply_keyboard_off_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.reply_keyboard_off_steps), style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onOpenKeyboardList,
                modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.OPEN_KEYBOARD_LIST),
            ) {
                Text(stringResource(R.string.reply_open_keyboard_list))
            }
        } else {
            Text(stringResource(R.string.reply_keyboard_how), style = MaterialTheme.typography.bodyMedium)
        }
        if (readiness == KeyboardReadiness.NO_MAIN_KEYBOARD) {
            Text(stringResource(R.string.reply_keyboard_choose_main), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag(ReplyScreenTags.CHOOSE_MAIN_KEYBOARD),
            ) {
                Text(stringResource(R.string.reply_open_settings))
            }
        }
    }
}

/** PLACEHOLDER names for the provisional goals; the owner decides the final wording. */
@StringRes
private fun ReplyGoal.labelRes(): Int = when (this) {
    ReplyGoal.KEEP_IT_GOING -> R.string.reply_goal_keep_it_going
    ReplyGoal.ASK_THEM_OUT -> R.string.reply_goal_ask_them_out
    ReplyGoal.MAKE_PLANS -> R.string.reply_goal_make_plans
    ReplyGoal.FLIRT -> R.string.reply_goal_flirt
    ReplyGoal.CLARIFY -> R.string.reply_goal_clarify
    ReplyGoal.SMOOTH_THINGS_OVER -> R.string.reply_goal_smooth_things_over
    ReplyGoal.END_KINDLY -> R.string.reply_goal_end_kindly
}

/** PLACEHOLDER names for the provisional tones; the owner decides the final wording. */
@StringRes
private fun ReplyTone.labelRes(): Int = when (this) {
    ReplyTone.PLAYFUL -> R.string.reply_tone_playful
    ReplyTone.WARM -> R.string.reply_tone_warm
    ReplyTone.CONFIDENT -> R.string.reply_tone_confident
    ReplyTone.DIRECT -> R.string.reply_tone_direct
    ReplyTone.CALM -> R.string.reply_tone_calm
}
