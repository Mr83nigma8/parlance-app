package app.parlance.feature.reply

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.gateway.ChatGptProblem
import app.parlance.core.gateway.ChatReadLimits
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.RewriteTurn
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.Writer
import app.parlance.core.gateway.takesSpice
import app.parlance.core.model.ConnectionId
import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.NextStep
import app.parlance.core.momentum.Sender
import app.parlance.core.replycheck.ReplyTip
import app.parlance.core.replycheck.ReplyTipKind
import app.parlance.feature.chatcheck.ChatSignals
import app.parlance.feature.keyboard.KeyboardReadiness
import app.parlance.feature.keyboard.openKeyboardList
import kotlinx.coroutines.launch

/** Test tags for the reply screen's controls, used by UI tests here and in the app. */
object ReplyScreenTags {
    const val CONVERSATION = "reply_conversation"
    const val PASTE = "reply_paste"
    const val CLEAR = "reply_clear"
    const val NAMES = "reply_names"
    const val NAMES_WARNING = "reply_names_warning"
    const val GET_IDEAS = "reply_get_ideas"
    const val FREE_TIMES = "reply_free_times"
    const val USE_GOAL = "reply_use_goal"
    const val CUSTOM_TONE = "reply_custom_tone"
    const val SPICE_NOTE = "reply_spice_note"
    const val MAKE_SPICIER = "reply_make_spicier"
    const val COOLED_DOWN = "reply_cooled_down"

    /** Who wrote the ideas, once there's a choice; or why it wasn't ChatGPT. */
    const val WRITTEN_BY = "reply_written_by"
    const val GEMINI_INSTEAD = "reply_gemini_instead"
    const val WRITER_SETTINGS = "reply_writer_settings"

    // The chat Parlance read for him, folded away so the ideas come first (2026-12-28).
    const val CHAT_CARD = "reply_chat_card"
    const val SHOW_ALL = "reply_show_all"
    const val HIDE_CHAT = "reply_hide_chat"
    const val STYLE_BAR = "reply_style_bar"
    const val WAITS_FOR_PERSON = "reply_waits_for_person"
    const val SAVE_THEM = "reply_save_them"

    fun stylePill(part: String): String = "reply_style_$part"

    /** Copies an idea and goes back to the app the chat came from. */
    fun copyAndGoBack(index: Int): String = "reply_copy_back_$index"

    /** Puts idea [index] in the box for his own words. */
    fun edit(index: Int): String = "reply_edit_$index"

    /** Opens About you, while Parlance has nothing there. */
    const val ABOUT_YOU = "reply_about_you"
    const val TOPIC = "reply_topic"
    const val FIND_PLAN = "reply_find_plan"
    const val FIND_DATES = "reply_find_dates"
    const val OPENER_HINT = "reply_opener_hint"
    const val PROBLEM = "reply_problem"

    // Who is this? & X Vault profiles (issue #62).
    const val PERSON_BANNER = "reply_person_banner"
    const val CHOOSE_PERSON = "reply_choose_person"
    const val CLEAR_PERSON = "reply_clear_person"
    const val MASK_PERSON_TOGGLE = "reply_mask_person_toggle"
    const val DETECTED_PERSON = "reply_detected_person"
    const val CONFIRM_DETECTED_PERSON = "reply_confirm_detected_person"
    const val DISMISS_DETECTED_PERSON = "reply_dismiss_detected_person"
    const val PERSON_ERROR = "reply_person_error"
    const val PICKER_CLOSE = "reply_picker_close"
    const val PICKER_SEARCH = "reply_picker_search"
    const val PICKER_ADD_PERSON = "reply_picker_add_person"
    const val PICKER_NONE = "reply_picker_none"
    const val PICKER_RETRY = "reply_picker_retry"
    const val CREATE_NAME = "reply_create_name"
    const val CREATE_PLATFORM_OTHER = "reply_create_platform_other"
    const val CREATE_OTHER_PLATFORM = "reply_create_other_platform"
    const val CREATE_HANDLE = "reply_create_handle"
    const val CREATE_ERROR = "reply_create_error"
    const val CREATE_SUBMIT = "reply_create_submit"
    const val CREATE_CANCEL = "reply_create_cancel"
    const val CONFIRM_LINK_SUBMIT = "reply_confirm_link_submit"
    const val CONFIRM_LINK_CANCEL = "reply_confirm_link_cancel"

    // No stale ideas & learned facts (issue #62).
    const val STALE_BANNER = "reply_stale_banner"
    const val REFRESH_IDEAS = "reply_refresh_ideas"
    const val LEARNED_FACTS = "reply_learned_facts"

    fun personOption(id: String): String = "reply_person_option_$id"
    fun createPlatform(channelKey: String): String = "reply_create_platform_$channelKey"
    fun learnedFact(id: Int): String = "reply_learned_fact_$id"
    fun saveLearnedFact(id: Int): String = "reply_learned_save_$id"
    fun dismissLearnedFact(id: Int): String = "reply_learned_dismiss_$id"
    fun savedLearnedFact(id: Int): String = "reply_learned_saved_$id"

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

    /** Under that note: show the chat-area frame over the app the chat came from (issue #61). */
    const val ADJUST_CHAT_AREA = "reply_adjust_chat_area"

    /** Usernames found in the chat, each with That's me and That's them (issue #61). */
    const val WHO_IS_WHO = "reply_who_is_who"

    /** Says the owner's username was saved, or couldn't be. */
    const val USERNAME_NOTE = "reply_username_note"

    /** That's me, for found username [index]. */
    fun nameMine(index: Int): String = "reply_name_mine_$index"

    /** That's them, for found username [index]. */
    fun nameTheirs(index: Int): String = "reply_name_theirs_$index"

    /** Opens Android's photo picker for up to 10 screenshots (issue #51). */
    const val ADD_SCREENSHOTS = "reply_add_screenshots"

    /** Opens the screen recording screen (issue #118). */
    const val ADD_RECORDING = "reply_add_recording"

    /** The picked screenshots' thumbnails. */
    const val SCREENSHOTS = "reply_screenshots"

    /** Sends the picked screenshots to Gemini to read. */
    const val READ_SCREENSHOTS = "reply_read_screenshots"
    const val READ_PROFILE = "reply_read_profile"
    const val PROFILE = "reply_profile"
    const val TEXT_IS_PROFILE = "reply_text_is_profile"
    const val TEXT_IS_CHAT = "reply_text_is_chat"
    const val PROFILE_SHOW_ALL = "reply_profile_show_all"

    fun spice(spice: ReplySpice): String = "reply_spice_${spice.name}"

    fun writer(writer: Writer): String = "reply_writer_${writer.name}"

    fun removeProfileLine(index: Int): String = "reply_profile_remove_$index"

    /** Why some pictures weren't added. */
    const val PICK_NOTE = "reply_pick_note"

    /** What the chat side is busy with: getting screenshots ready, reading them, or working out senders. */
    const val CHAT_PROGRESS = "reply_chat_progress"

    /** Why reading the chat gave nothing, beside the chat. */
    const val CHAT_PROBLEM = "reply_chat_problem"

    /** Under that problem, when Settings can fix it. */
    const val CHAT_OPEN_SETTINGS = "reply_chat_open_settings"

    /** The bubbles: who said what. */
    const val MESSAGES = "reply_messages"

    /** Asks Gemini who sent the messages that have no sender yet. */
    const val SORT_SENDERS = "reply_sort_senders"

    /** Swaps Me and Them on every message. */
    const val SWAP_SENDERS = "reply_swap_senders"

    /** Says a message was removed, with Undo (issue #57). */
    const val REMOVED_SNACKBAR = "reply_removed_snackbar"

    fun screenshot(index: Int): String = "reply_screenshot_$index"

    fun removeScreenshot(index: Int): String = "reply_remove_screenshot_$index"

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
 * The reply screen: paste or share a conversation or add screenshots, check who sent each message,
 * pick a goal and a tone, then copy one of the suggested replies or insert it with Parlance
 * Keyboard. Nobody types "Me:" or "Them:": Gemini reads screenshots and works out who sent pasted
 * lines, and a tap on a bubble fixes a sender. Parlance never sends anything itself. Gemini is
 * called with the owner's key, which is set in Settings, and only when the owner taps.
 *
 * Narrow windows, such as the Galaxy Z Fold8's cover screen, show one column. Wide windows, such
 * as the inner screen, show the conversation, goal and tone in one pane and the suggestions in
 * another. Folding or unfolding switches the layout and keeps everything on the screen.
 *
 * A chat read from the screen with Parlance's bubble arrives with a note that Me and Them are
 * guesses. [onReadScreenshotInstead], when given, offers to read one screenshot of it instead.
 * **Adjust chat area** shows the chat-area frame over the app it came from and closes this screen,
 * and usernames found in it are offered as That's me and That's them (issue #61).
 */
@Composable
fun ReplyScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onReadScreenshotInstead: (() -> Unit)? = null,
    onAddRecording: (() -> Unit)? = null,
    onFindPlan: ((chat: String, person: ConnectionId?) -> Unit)? = null,
    onFindDates: ((profile: String, person: ConnectionId?) -> Unit)? = null,
    onOpenAboutYou: (() -> Unit)? = null,
    viewModel: ReplyViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val clipLabel = stringResource(R.string.reply_clip_label)
    val focus = LocalFocusManager.current
    // A box he typed in keeps the cursor, and with it the keyboard came back over the ideas (his recording, 2026-12-30).
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { focus.clearFocus() }
    // Beside the chat there's nowhere to go back to: it's already on the screen.
    val goBackToChat: ((String) -> Unit)? = if (viewModel.state.canGoBack && activity?.isInMultiWindowMode == false) {
        { text ->
            copyToClipboard(context, clipLabel, text)
            Toast.makeText(context.applicationContext, R.string.reply_copied_go_paste, Toast.LENGTH_LONG).show()
            activity.moveTaskToBack(true)
        }
    } else {
        null
    }
    // Android's photo picker: the owner chooses the pictures, and Parlance gets only those.
    val pickScreenshots = rememberLauncherForActivityResult(
        remember { ActivityResultContracts.PickMultipleVisualMedia(ChatReadLimits.MAX_SCREENSHOTS) },
    ) { uris -> viewModel.onScreenshotsPicked(uris) }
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
        onAddScreenshots = {
            try {
                pickScreenshots.launch(
                    PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build(),
                )
            } catch (missing: ActivityNotFoundException) {
                viewModel.onPickerMissing()
            }
        },
        onAddRecording = onAddRecording,
        onFindPlan = onFindPlan,
        onFindDates = onFindDates,
        onRemoveScreenshot = viewModel::onRemoveScreenshot,
        onReadScreenshots = viewModel::onReadScreenshots,
        onReadProfile = viewModel::onReadProfile,
        onTextIsProfile = viewModel::onTextIsProfile,
        onTextIsChat = viewModel::onTextIsChat,
        onRemoveProfileLine = viewModel::onRemoveProfileLine,
        onSwitchSpeaker = viewModel::onSwitchSpeaker,
        onRemoveMessage = viewModel::onRemoveMessage,
        onUndoRemoval = viewModel::onUndoRemoval,
        onRemovalSettled = viewModel::onRemovalSettled,
        onSwapSpeakers = viewModel::onSwapSpeakers,
        onSortSenders = viewModel::onSortSenders,
        onGoalChange = viewModel::onGoalChange,
        onToneChange = viewModel::onToneChange,
        onCustomToneChange = viewModel::onCustomToneChange,
        onSpiceChange = viewModel::onSpiceChange,
        onWriterChange = viewModel::onWriterChange,
        onMakeSpicier = {
            focus.clearFocus()
            viewModel.onMakeSpicier()
        },
        onIdeasInView = viewModel::onIdeasInView,
        onUseFreeTimes = viewModel::onUseFreeTimes,
        onCalendarDenied = viewModel::onCalendarDenied,
        onRemoveFreeTime = viewModel::onRemoveFreeTime,
        onRewriteDraft = { turn ->
            focus.clearFocus()
            viewModel.onRewriteDraft(turn)
        },
        onUseRewrite = viewModel::onUseRewrite,
        onEditIdea = viewModel::onEditIdea,
        onCopyRewrite = { index, text ->
            copyToClipboard(context, clipLabel, text)
            viewModel.onRewriteCopied(index)
        },
        onRewriteGoBack = goBackToChat?.let { back ->
            { index, text ->
                viewModel.onRewriteCopied(index)
                back(text)
            }
        },
        onOpenAboutYou = onOpenAboutYou,
        onGetReplies = {
            focus.clearFocus()
            viewModel.onGetReplies()
        },
        onCopy = { index, text ->
            copyToClipboard(context, clipLabel, text)
            viewModel.onCopied(index)
        },
        onCopyAndGoBack = goBackToChat?.let { back ->
            { index, text ->
                viewModel.onCopied(index)
                back(text)
            }
        },
        onToggleTucked = viewModel::onToggleTucked,
        onUseWithKeyboard = viewModel::onUseWithKeyboard,
        onOpenKeyboardList = { openKeyboardList(context) },
        onReadScreenshotInstead = onReadScreenshotInstead,
        // The frame goes over the chat app, so this screen closes once it shows.
        onAdjustChatArea = { if (viewModel.onAdjustChatArea()) activity?.finish() },
        onMarkName = viewModel::onMarkName,
        onOpenPersonPicker = viewModel::onOpenPersonPicker,
        onClosePersonPicker = viewModel::onClosePersonPicker,
        onPickerBack = { viewModel.onPickerBack() },
        onPickerQueryChange = viewModel::onPickerQueryChange,
        onRetryPeopleList = viewModel::onRetryPeopleList,
        onSelectPerson = viewModel::onSelectPerson,
        onClearPerson = viewModel::onClearPerson,
        onRemoveTopic = viewModel::onRemoveTopic,
        onToggleMaskPersonName = viewModel::onToggleMaskPersonName,
        onConfirmDetectedPerson = viewModel::onConfirmDetectedPerson,
        onDismissDetectedPerson = viewModel::onDismissDetectedPerson,
        onStartCreatePerson = viewModel::onStartCreatePerson,
        onCreateNameChange = viewModel::onCreatePersonNameChange,
        onCreatePlatformChange = viewModel::onCreatePersonPlatformChange,
        onCreateHandleChange = viewModel::onCreatePersonHandleChange,
        onSubmitCreatePerson = viewModel::onSubmitCreatePerson,
        onConfirmCreateLink = viewModel::onConfirmCreateLink,
        onSaveLearnedFact = viewModel::onSaveLearnedFact,
        onDismissLearnedFact = viewModel::onDismissLearnedFact,
        onDraftCheckChange = viewModel::onDraftCheckChange,
        onDraftCheckPaste = { readClipboardText(context)?.let(viewModel::onDraftCheckChange) },
        onDraftCheckCopy = {
            copyToClipboard(context, clipLabel, viewModel.state.draftCheckText)
            viewModel.onDraftCheckCopied()
        },
        onDraftCheckClear = viewModel::onClearDraftCheck,
        onDismissDraftTip = viewModel::onDismissDraftTip,
        onDismissSuggestionTip = viewModel::onDismissSuggestionTip,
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
    onAddScreenshots: () -> Unit,
    onAddRecording: (() -> Unit)?,
    onFindPlan: ((String, ConnectionId?) -> Unit)?,
    onFindDates: ((String, ConnectionId?) -> Unit)?,
    onRemoveScreenshot: (Int) -> Unit,
    onReadScreenshots: () -> Unit,
    onReadProfile: () -> Unit,
    onTextIsProfile: () -> Unit,
    onTextIsChat: () -> Unit,
    onRemoveProfileLine: (Int) -> Unit,
    onSwitchSpeaker: (Int) -> Unit,
    onRemoveMessage: (Int) -> Unit,
    onUndoRemoval: () -> Unit,
    onRemovalSettled: (Int) -> Unit,
    onSwapSpeakers: () -> Unit,
    onSortSenders: () -> Unit,
    onGoalChange: (ReplyGoal) -> Unit,
    onToneChange: (ReplyTone) -> Unit,
    onCustomToneChange: (String) -> Unit,
    onSpiceChange: (ReplySpice) -> Unit,
    onWriterChange: (Writer) -> Unit,
    onMakeSpicier: () -> Unit,
    onIdeasInView: () -> Unit,
    onUseFreeTimes: () -> Unit,
    onCalendarDenied: () -> Unit,
    onRemoveFreeTime: (Int) -> Unit,
    onRewriteDraft: (RewriteTurn?) -> Unit,
    onUseRewrite: (Int) -> Unit,
    onEditIdea: (Int) -> Unit,
    onCopyRewrite: (index: Int, text: String) -> Unit,
    onRewriteGoBack: ((index: Int, text: String) -> Unit)?,
    onOpenAboutYou: (() -> Unit)?,
    onGetReplies: () -> Unit,
    onCopy: (index: Int, text: String) -> Unit,
    onCopyAndGoBack: ((index: Int, text: String) -> Unit)?,
    onToggleTucked: () -> Unit,
    onUseWithKeyboard: (Int) -> Unit,
    onOpenKeyboardList: () -> Unit,
    onReadScreenshotInstead: (() -> Unit)?,
    onAdjustChatArea: () -> Unit,
    onMarkName: (Int, Speaker) -> Unit,
    onOpenPersonPicker: () -> Unit,
    onClosePersonPicker: () -> Unit,
    onPickerBack: () -> Unit,
    onPickerQueryChange: (String) -> Unit,
    onRetryPeopleList: () -> Unit,
    onSelectPerson: (ConnectionId) -> Unit,
    onClearPerson: () -> Unit,
    onRemoveTopic: () -> Unit,
    onToggleMaskPersonName: (Boolean) -> Unit,
    onConfirmDetectedPerson: () -> Unit,
    onDismissDetectedPerson: () -> Unit,
    onStartCreatePerson: () -> Unit,
    onCreateNameChange: (String) -> Unit,
    onCreatePlatformChange: (ReplyPlatformChoice) -> Unit,
    onCreateHandleChange: (String) -> Unit,
    onSubmitCreatePerson: () -> Unit,
    onConfirmCreateLink: () -> Unit,
    onSaveLearnedFact: (Int) -> Unit,
    onDismissLearnedFact: (Int) -> Unit,
    onDraftCheckChange: (String) -> Unit,
    onDraftCheckPaste: () -> Unit,
    onDraftCheckCopy: () -> Unit,
    onDraftCheckClear: () -> Unit,
    onDismissDraftTip: (ReplyTipKind) -> Unit,
    onDismissSuggestionTip: (Int, ReplyTipKind) -> Unit,
    paneLayout: PaneLayout,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    RemovalSnackbar(state.undoableRemoval, snackbarHostState, onUndoRemoval, onRemovalSettled)
    BackHandler(enabled = state.personPicker != null) { onPickerBack() }
    // His own words, further down: an idea he wants to change goes there, and so does the screen.
    val ownWords = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    // Asked for from somewhere else on the screen, or on another one: show the progress, then the ideas.
    val ideas = remember { BringIntoViewRequester() }
    LaunchedEffect(state.jumpToIdeas, state.isLoading) {
        if (!state.jumpToIdeas) return@LaunchedEffect
        withFrameNanos {}
        ideas.bringIntoView()
        if (!state.isLoading) onIdeasInView()
    }
    // Safe drawing includes the on-screen keyboard, so the panes end above it and the focused
    // conversation field scrolls into view above the keyboard, on the cover and inner screens.
    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        val pickerStep = state.personPicker
        if (pickerStep != null) {
            PersonPickerView(
                step = pickerStep,
                hasSelectedPerson = state.selectedPerson != null,
                onBack = onPickerBack,
                onClose = onClosePersonPicker,
                onQueryChange = onPickerQueryChange,
                onRetry = onRetryPeopleList,
                onSelectPerson = onSelectPerson,
                onClearPerson = onClearPerson,
                onStartCreate = onStartCreatePerson,
                onCreateNameChange = onCreateNameChange,
                onCreatePlatformChange = onCreatePlatformChange,
                onCreateHandleChange = onCreateHandleChange,
                onSubmitCreate = onSubmitCreatePerson,
                onConfirmCreateLink = onConfirmCreateLink,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            TopBar(canClear = state.canClear, onBack = onBack, onOpenSettings = onOpenSettings, onClear = onClear)
        PersonHeaderBar(
            state = state,
            onOpenPicker = onOpenPersonPicker,
            onClearPerson = onClearPerson,
            onConfirmDetected = onConfirmDetectedPerson,
            onDismissDetected = onDismissDetectedPerson,
            onSaveThem = onStartCreatePerson,
        )
        AdaptivePanes(
            paneLayout = paneLayout,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onePaneModifier = Modifier.testTag(ReplyScreenTags.ONE_PANE),
            firstPaneModifier = Modifier.testTag(ReplyScreenTags.INPUT_PANE),
            secondPaneModifier = Modifier.testTag(ReplyScreenTags.SUGGESTIONS_PANE),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            spacing = 16.dp,
            first = {
                if (state.tucked) {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ChatCard(state, onToggleTucked)
                        ChatStatus(state, onOpenSettings)
                        StyleBar(state, onGoalChange, onToneChange, onCustomToneChange, onSpiceChange, onWriterChange)
                        if (state.goal == ReplyGoal.ASK_THEM_OUT || state.goal == ReplyGoal.MAKE_PLANS) {
                            FreeTimes(state, onUseFreeTimes, onCalendarDenied, onRemoveFreeTime)
                        }
                        // The inner screen has room for the chat itself beside the ideas.
                        if (paneLayout == PaneLayout.TWO_PANE && state.messages.isNotEmpty()) {
                            MessageList(state, onSwitchSpeaker, onRemoveMessage, onSwapSpeakers, onSortSenders, onTextIsProfile)
                        }
                        if (paneLayout == PaneLayout.TWO_PANE && state.profile.isNotEmpty()) {
                            TheirProfile(state, onRemoveProfileLine, onTextIsChat)
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (state.canFoldAway) {
                            TextButton(onClick = onToggleTucked, modifier = Modifier.testTag(ReplyScreenTags.HIDE_CHAT)) {
                                Text(stringResource(R.string.reply_hide_chat))
                            }
                        }
                        state.origin?.let { origin ->
                            CaptureNote(origin, onReadScreenshotInstead, onAdjustChatArea.takeIf { state.canAdjustChatArea })
                        }
                        if (state.names.isNotEmpty()) WhoIsWho(state, onMarkName)
                        ConversationInput(
                            text = state.conversationText,
                            hasMessages = state.messages.isNotEmpty(),
                            canAddScreenshots = state.canSend && state.screenshots.size < ChatReadLimits.MAX_SCREENSHOTS,
                            onChange = onConversationChange,
                            onPaste = onPaste,
                            onAddScreenshots = onAddScreenshots,
                            canAddRecording = state.canSend,
                            onAddRecording = onAddRecording,
                        )
                        if (state.screenshots.isNotEmpty() || state.pickNote != null) {
                            ScreenshotStrip(state, onRemoveScreenshot, onReadScreenshots, onReadProfile)
                        }
                        ChatStatus(state, onOpenSettings)
                        if (state.messages.isNotEmpty()) {
                            MessageList(state, onSwitchSpeaker, onRemoveMessage, onSwapSpeakers, onSortSenders, onTextIsProfile)
                        }
                        if (state.messages.isNotEmpty()) WhatNow(state, onGoalChange)
                        if (state.profile.isNotEmpty() || state.textIsProfile) {
                            TheirProfile(state, onRemoveProfileLine, onTextIsChat)
                        }
                        if (state.selectedPerson != null) {
                            FilterChip(
                                selected = state.maskPersonName,
                                onClick = { onToggleMaskPersonName(!state.maskPersonName) },
                                label = { Text(stringResource(R.string.reply_person_mask_name, state.writer.displayName())) },
                                modifier = Modifier.testTag(ReplyScreenTags.MASK_PERSON_TOGGLE),
                            )
                        }
                        NamesInput(
                            text = state.namesText,
                            tooLongCount = state.namesTooLongCount,
                            overLimitCount = state.namesOverLimitCount,
                            onChange = onNamesChange,
                        )
                        ChoiceGroup(R.string.reply_goal_title, ReplyGoal.entries, state.goal, { it.labelRes() }, onGoalChange)
                        if (state.goal == ReplyGoal.ASK_THEM_OUT || state.goal == ReplyGoal.MAKE_PLANS) {
                            FreeTimes(state, onUseFreeTimes, onCalendarDenied, onRemoveFreeTime)
                        }
                        ChoiceGroup(R.string.reply_tone_title, ReplyTone.entries, state.tone, { it.labelRes() }, onToneChange)
                        if (state.tone == ReplyTone.CUSTOM) CustomTone(state.customTone, onCustomToneChange)
                        if (state.goal.takesSpice) Spice(state, onSpiceChange)
                        if (state.canChooseWriter) WriterChoices(state.writer, onWriterChange)
                        val topic = state.topic
                        if (topic != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.reply_topic, topic),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).testTag(ReplyScreenTags.TOPIC),
                                )
                                TextButton(onClick = onRemoveTopic) { Text(stringResource(R.string.reply_topic_remove)) }
                            }
                        }
                        val selectedPerson = state.selectedPerson
                        if (state.isOpenerMode && state.profile.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.reply_opener_hint_profile),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag(ReplyScreenTags.OPENER_HINT),
                            )
                        } else if (state.isOpenerMode && selectedPerson != null) {
                            Text(
                                text = stringResource(
                                    if (selectedPerson.confirmedFacts.isNotEmpty()) {
                                        R.string.reply_opener_hint_with_details
                                    } else {
                                        R.string.reply_opener_hint_empty
                                    },
                                    selectedPerson.displayName,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag(ReplyScreenTags.OPENER_HINT),
                            )
                        }
                        GetIdeas(state, onGetReplies)
                    }
                }
            },
            second = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Results(
                        state = state,
                        showEmptyHint = paneLayout == PaneLayout.TWO_PANE,
                        modifier = Modifier.bringIntoViewRequester(ideas),
                        onOpenSettings = onOpenSettings,
                        onRefreshIdeas = onGetReplies,
                        onMakeSpicier = onMakeSpicier,
                        onCopy = onCopy,
                        onCopyAndGoBack = onCopyAndGoBack,
                        onEditIdea = { index ->
                            onEditIdea(index)
                            scope.launch {
                                withFrameNanos {}
                                ownWords.bringIntoView()
                            }
                        },
                        onUseWithKeyboard = onUseWithKeyboard,
                        onOpenKeyboardList = onOpenKeyboardList,
                        onSaveLearnedFact = onSaveLearnedFact,
                        onDismissLearnedFact = onDismissLearnedFact,
                        onDismissSuggestionTip = onDismissSuggestionTip,
                    )
                    if (state.tucked) {
                        if (state.waitsForPerson) {
                            Text(
                                text = stringResource(R.string.reply_waits_for_person),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.testTag(ReplyScreenTags.WAITS_FOR_PERSON),
                            )
                        }
                        if (!state.isLoading) GetIdeas(state, onGetReplies)
                        if (state.messages.isNotEmpty()) WhatNow(state, onGoalChange)
                    }
                    CheckMyOwnMessageCard(
                        modifier = Modifier.bringIntoViewRequester(ownWords),
                        draftText = state.draftCheckText,
                        tips = state.draftCheckTips,
                        copied = state.draftCheckCopied,
                        onDraftChange = onDraftCheckChange,
                        onPaste = onDraftCheckPaste,
                        onCopy = onDraftCheckCopy,
                        onClear = onDraftCheckClear,
                        onDismissTip = onDismissDraftTip,
                        canRewrite = state.canRewrite,
                        rewriting = state.work == ChatWork.REWRITING,
                        rewrites = state.draftRewrites,
                        copiedRewrite = state.copiedRewrite,
                        // Cooler ones were tried too, so turning Spice down wouldn't help.
                        problem = state.draftProblem?.let { problemText(it, state.writer, rewriting = true) },
                        writer = state.writer,
                        insteadOf = state.rewrittenInsteadOf,
                        onOpenSettings = onOpenSettings,
                        onRewrite = onRewriteDraft,
                        onUseRewrite = onUseRewrite,
                        onCopyRewrite = onCopyRewrite,
                        onCopyAndGoBack = onRewriteGoBack,
                    )
                    if (onOpenAboutYou != null && state.knowsNothingAboutHim) {
                        TextButton(onClick = onOpenAboutYou, modifier = Modifier.testTag(ReplyScreenTags.ABOUT_YOU)) {
                            Text(stringResource(R.string.reply_about_you))
                        }
                    }
                    if (onFindDates != null && (state.profile.isNotEmpty() || state.selectedPerson != null)) {
                        TextButton(
                            onClick = { onFindDates(state.profile.joinToString("\n"), state.selectedPerson?.id) },
                            modifier = Modifier.testTag(ReplyScreenTags.FIND_DATES),
                        ) {
                            Text(stringResource(R.string.reply_find_dates))
                        }
                    }
                    if (onFindPlan != null && state.messages.isNotEmpty()) {
                        TextButton(
                            onClick = { onFindPlan(state.messages.joinToString("\n") { it.text }, state.selectedPerson?.id) },
                            modifier = Modifier.testTag(ReplyScreenTags.FIND_PLAN),
                        ) {
                            Text(stringResource(R.string.reply_find_plan))
                        }
                    }
                }
            },
        )
        // Below the panes rather than over them, so it never covers Get reply ideas or a message: the
        // panes give it room while it shows. Above the keyboard, and no wider than a column.
            SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.CenterHorizontally)) { data ->
                Snackbar(
                    data,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .widthIn(max = MaxContentWidth)
                        .testTag(ReplyScreenTags.REMOVED_SNACKBAR),
                )
            }
        }
    }
}

/** The gold button that asks for ideas, or for other ones. */
@Composable
private fun GetIdeas(state: ReplyUiState, onGetReplies: () -> Unit) {
    Button(
        onClick = onGetReplies,
        enabled = state.canAsk,
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.GET_IDEAS),
    ) {
        Text(
            stringResource(
                when {
                    state.outcome is ReplyOutcome.Suggestions && !state.ideasAreStale -> R.string.reply_get_different
                    state.isOpenerMode -> R.string.reply_start_conversation
                    else -> R.string.reply_get_ideas
                },
            ),
        )
    }
}

/**
 * After a message is removed, a snackbar says so and offers Undo, for 10 seconds or longer when
 * TalkBack needs it (issue #57). It goes as soon as Undo can't work any more: after another
 * removal (which gets its own), any other change to the chat, or a request to Gemini.
 */
@Composable
private fun RemovalSnackbar(removal: Int?, hostState: SnackbarHostState, onUndo: () -> Unit, onSettled: (Int) -> Unit) {
    val message = stringResource(R.string.reply_message_removed)
    val undo = stringResource(R.string.reply_undo)
    val undoNow by rememberUpdatedState(onUndo)
    val settle by rememberUpdatedState(onSettled)
    LaunchedEffect(removal, hostState) {
        // A new key cancels the last snackbar's wait, which takes that snackbar away.
        if (removal == null) return@LaunchedEffect
        when (hostState.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> undoNow()
            SnackbarResult.Dismissed -> settle(removal)
        }
    }
}

@Composable
private fun TopBar(canClear: Boolean, onBack: () -> Unit, onOpenSettings: () -> Unit, onClear: () -> Unit) {
    app.parlance.core.designsystem.header.ScreenHeader(
        title = stringResource(R.string.reply_title),
        onBack = onBack,
        backDescription = stringResource(R.string.reply_back),
        actions = {
            TextButton(onClick = onClear, enabled = canClear, modifier = Modifier.testTag(ReplyScreenTags.CLEAR)) {
                Text(stringResource(R.string.reply_clear))
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.testTag(ReplyScreenTags.SETTINGS)) {
                Icon(
                    painter = painterResource(R.drawable.reply_ic_settings),
                    contentDescription = stringResource(R.string.reply_settings),
                )
            }
        },
    )
}

/**
 * The senders were guessed, by Parlance from the screen or by Gemini: say how, that a tap fixes
 * them, and after screen reading offer a screenshot instead.
 */
@Composable
private fun CaptureNote(origin: ChatOrigin, onReadScreenshotInstead: (() -> Unit)?, onAdjustChatArea: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CAPTURE_NOTE),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                when (origin) {
                    ChatOrigin.SCREEN_READING -> R.string.reply_capture_screen
                    ChatOrigin.ASSIST_SCREENSHOT -> R.string.reply_capture_screenshot
                    ChatOrigin.SCREENSHOTS -> R.string.reply_capture_screenshots
                    ChatOrigin.RECORDING -> R.string.reply_capture_recording
                    ChatOrigin.SORTED_TEXT -> R.string.reply_capture_sorted
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (origin == ChatOrigin.SCREEN_READING && onReadScreenshotInstead != null) {
            OutlinedButton(onClick = onReadScreenshotInstead, modifier = Modifier.testTag(ReplyScreenTags.READ_SCREENSHOT)) {
                Text(stringResource(R.string.reply_capture_read_screenshot))
            }
        }
        if (onAdjustChatArea != null) {
            Text(
                text = stringResource(R.string.reply_adjust_chat_area_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onAdjustChatArea, modifier = Modifier.testTag(ReplyScreenTags.ADJUST_CHAT_AREA)) {
                Text(stringResource(R.string.reply_adjust_chat_area))
            }
        }
    }
}

/**
 * Who's who (issue #61): the usernames found in the chat, each with That's me and That's them. One
 * tap labels every message under that name; That's me also saves it as the owner's username there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhoIsWho(state: ReplyUiState, onMarkName: (Int, Speaker) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.WHO_IS_WHO),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = stringResource(R.string.reply_who_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(R.string.reply_who_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.names.forEachIndexed { index, chip ->
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = chip.name,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.align(Alignment.CenterVertically).widthIn(max = 200.dp),
                )
                FilterChip(
                    selected = chip.role == Speaker.ME,
                    onClick = { onMarkName(index, Speaker.ME) },
                    label = { Text(stringResource(R.string.reply_name_mine)) },
                    modifier = Modifier.testTag(ReplyScreenTags.nameMine(index)),
                )
                FilterChip(
                    selected = chip.role == Speaker.THEM,
                    onClick = { onMarkName(index, Speaker.THEM) },
                    label = { Text(stringResource(R.string.reply_name_theirs)) },
                    modifier = Modifier.testTag(ReplyScreenTags.nameTheirs(index)),
                )
            }
        }
        state.usernameNote?.let { note ->
            Text(
                text = when (note) {
                    is UsernameNote.Saved -> stringResource(R.string.reply_username_saved, note.platform)
                    UsernameNote.NotSaved -> stringResource(R.string.reply_username_not_saved)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (note == UsernameNote.NotSaved) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(ReplyScreenTags.USERNAME_NOTE),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConversationInput(
    text: String,
    hasMessages: Boolean,
    canAddScreenshots: Boolean,
    onChange: (String) -> Unit,
    onPaste: () -> Unit,
    onAddScreenshots: () -> Unit,
    canAddRecording: Boolean,
    onAddRecording: (() -> Unit)?,
) {
    // With a chat already read from the screen or screenshots, the field is for adding to it.
    val adding = hasMessages && text.isEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.reply_conversation_hint), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = text,
            onValueChange = onChange,
            label = { Text(stringResource(if (adding) R.string.reply_conversation_label_more else R.string.reply_conversation_label)) },
            placeholder = { Text(stringResource(R.string.reply_conversation_placeholder)) },
            minLines = if (adding) 1 else 4,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CONVERSATION),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPaste, modifier = Modifier.testTag(ReplyScreenTags.PASTE)) {
                Text(stringResource(R.string.reply_paste))
            }
            OutlinedButton(
                onClick = onAddScreenshots,
                enabled = canAddScreenshots,
                modifier = Modifier.testTag(ReplyScreenTags.ADD_SCREENSHOTS),
            ) {
                Text(stringResource(R.string.reply_add_screenshots))
            }
            if (onAddRecording != null) {
                OutlinedButton(
                    onClick = onAddRecording,
                    enabled = canAddRecording,
                    modifier = Modifier.testTag(ReplyScreenTags.ADD_RECORDING),
                ) {
                    Text(stringResource(R.string.reply_add_recording))
                }
            }
        }
    }
}

/**
 * The picked screenshots as thumbnails, each with a button that leaves it out, and the button that
 * sends them to Gemini. They stay in memory only, so more can be added and all read again.
 */
@Composable
private fun ScreenshotStrip(state: ReplyUiState, onRemove: (Int) -> Unit, onRead: () -> Unit, onReadProfile: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.SCREENSHOTS),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.screenshots.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.screenshots.forEachIndexed { index, thumbnail ->
                    ScreenshotThumbnail(index, thumbnail, canRemove = state.canSend, onRemove = { onRemove(index) })
                }
            }
            if (state.screenshotsRead) {
                Text(
                    text = stringResource(R.string.reply_screenshots_read),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Button(
                    onClick = onRead,
                    enabled = state.canSend,
                    modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.READ_SCREENSHOTS),
                ) {
                    Text(pluralStringResource(R.plurals.reply_read_screenshots, state.screenshots.size, state.screenshots.size))
                }
                OutlinedButton(
                    onClick = onReadProfile,
                    enabled = state.canSend,
                    modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.READ_PROFILE),
                ) {
                    Text(stringResource(R.string.reply_read_profile))
                }
                Text(
                    text = stringResource(R.string.reply_screenshots_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.pickNote?.let { note ->
            Column(modifier = Modifier.testTag(ReplyScreenTags.PICK_NOTE), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (note.pickerMissing) Text(stringResource(R.string.reply_pick_no_picker), style = MaterialTheme.typography.bodyMedium)
                if (note.unreadable > 0) {
                    Text(pluralStringResource(R.plurals.reply_pick_unreadable, note.unreadable, note.unreadable), style = MaterialTheme.typography.bodyMedium)
                }
                if (note.overLimit > 0) {
                    Text(pluralStringResource(R.plurals.reply_pick_over_limit, note.overLimit, note.overLimit), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ScreenshotThumbnail(index: Int, thumbnail: ImageBitmap, canRemove: Boolean, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(modifier = Modifier.testTag(ReplyScreenTags.screenshot(index))) {
        Image(
            bitmap = thumbnail,
            contentDescription = stringResource(R.string.reply_screenshot_number, index + 1),
            contentScale = ContentScale.Crop,
            alignment = Alignment.BottomCenter,
            modifier = Modifier
                .width(64.dp)
                .height(112.dp)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        )
        IconButton(
            onClick = onRemove,
            enabled = canRemove,
            modifier = Modifier.align(Alignment.TopEnd).size(48.dp).testTag(ReplyScreenTags.removeScreenshot(index)),
        ) {
            Icon(
                painter = painterResource(R.drawable.reply_ic_close),
                contentDescription = stringResource(R.string.reply_remove_screenshot, index + 1),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(24.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    .padding(2.dp),
            )
        }
    }
}

/** What the chat side is busy with, or why reading the chat gave nothing. */
@Composable
private fun ChatStatus(state: ReplyUiState, onOpenSettings: () -> Unit) {
    val busy = when (state.work) {
        ChatWork.PREPARING_SCREENSHOTS -> R.string.reply_preparing_screenshots
        ChatWork.READING_SCREENSHOTS -> R.string.reply_reading_screenshots
        ChatWork.READING_PROFILE -> R.string.reply_reading_profile
        // On the way to reply ideas, the progress shows where the ideas will appear instead.
        ChatWork.SORTING_SENDERS -> R.string.reply_sorting_senders.takeIf { !state.isLoading }
        ChatWork.GETTING_IDEAS, ChatWork.REWRITING, null -> null
    }
    if (busy != null) {
        Row(
            modifier = Modifier.testTag(ReplyScreenTags.CHAT_PROGRESS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
            Text(stringResource(busy))
        }
    }
    val notice = state.chatNotice ?: return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = chatProblemText(notice),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(ReplyScreenTags.CHAT_PROBLEM),
        )
        if (notice is ChatNotice.Failed && notice.problem.toReplyOutcome().settingsCanFix()) {
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.testTag(ReplyScreenTags.CHAT_OPEN_SETTINGS)) {
                Text(stringResource(R.string.reply_open_settings))
            }
        }
    }
}

/** Why reading the chat gave nothing, in plain words. */
@Composable
private fun chatProblemText(notice: ChatNotice): String = when (notice) {
    ChatNotice.NothingFound -> stringResource(R.string.reply_read_nothing_found)
    ChatNotice.NoProfile -> stringResource(R.string.reply_read_no_profile)
    ChatNotice.NoMessages -> stringResource(R.string.reply_read_no_messages)
    ChatNotice.Under18 -> stringResource(R.string.reply_read_under_18)
    is ChatNotice.Failed -> when (val problem = notice.problem) {
        GeminiProblem.NoKey -> stringResource(R.string.reply_read_problem_no_key)
        GeminiProblem.Blocked -> stringResource(R.string.reply_read_problem_blocked)
        GeminiProblem.Unavailable -> stringResource(R.string.reply_read_problem_unavailable)
        // The rest read the same whatever was asked.
        // Gemini reads chats and pictures, whoever writes the ideas.
        else -> problemText(problem.toReplyOutcome(), Writer.GEMINI)
    }
}

/** Names to hide from Gemini. Optional; kept in memory only, like the conversation. */
@Composable
private fun NamesInput(
    text: String,
    tooLongCount: Int,
    overLimitCount: Int,
    onChange: (String) -> Unit,
) {
    val hasWarning = tooLongCount > 0 || overLimitCount > 0
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = onChange,
            label = { Text(stringResource(R.string.reply_names_label)) },
            supportingText = { Text(stringResource(R.string.reply_names_hint)) },
            isError = hasWarning,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.NAMES),
        )
        if (hasWarning) {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp).testTag(ReplyScreenTags.NAMES_WARNING),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (tooLongCount > 0) {
                    Text(
                        text = pluralStringResource(R.plurals.reply_names_too_long, tooLongCount, tooLongCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (overLimitCount > 0) {
                    Text(
                        text = pluralStringResource(R.plurals.reply_names_over_limit, overLimitCount, overLimitCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/**
 * Who said what, as chat bubbles: the owner's on the right, the other person's on the left, and
 * any whose sender isn't known yet in the middle. Tapping a bubble switches its sender; touching
 * and holding one removes it, with Undo (issue #57).
 */
@Composable
private fun MessageList(
    state: ReplyUiState,
    onSwitchSpeaker: (Int) -> Unit,
    onRemoveMessage: (Int) -> Unit,
    onSwapSpeakers: () -> Unit,
    onSortSenders: () -> Unit,
    onTextIsProfile: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.MESSAGES),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.reply_messages_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (state.messages.count { it.speaker != null } >= 2) {
                TextButton(onClick = onSwapSpeakers, modifier = Modifier.testTag(ReplyScreenTags.SWAP_SENDERS)) {
                    Text(stringResource(R.string.reply_swap_senders))
                }
            }
        }
        if (state.needsSorting) {
            Text(stringResource(R.string.reply_needs_sorting), style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(
                onClick = onSortSenders,
                enabled = state.canSend,
                modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.SORT_SENDERS),
            ) {
                Text(stringResource(R.string.reply_sort_senders))
            }
        }
        if (state.couldBeProfile) {
            TextButton(
                onClick = onTextIsProfile,
                enabled = state.canSend,
                modifier = Modifier.testTag(ReplyScreenTags.TEXT_IS_PROFILE),
            ) {
                Text(stringResource(R.string.reply_text_is_profile))
            }
        }
        Text(
            text = stringResource(if (state.needsSorting) R.string.reply_remove_hint else R.string.reply_bubbles_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.messages.forEachIndexed { index, message ->
            Bubble(index, message, canRemove = state.canRemoveMessages, onSwitchSpeaker = onSwitchSpeaker, onRemove = onRemoveMessage)
        }
        if (state.leftOutMessages > 0) {
            Text(
                text = pluralStringResource(R.plurals.reply_left_out, state.leftOutMessages, state.leftOutMessages),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** What he could do next in this chat, and anything to be careful about, from Chat check on the phone. */
@Composable
private fun WhatNow(state: ReplyUiState, onGoalChange: (ReplyGoal) -> Unit) {
    val messages = remember(state.messages) {
        state.messages.map { message ->
            val sender = when (message.speaker) {
                Speaker.ME -> Sender.ME
                Speaker.THEM -> Sender.THEM
                null -> Sender.UNKNOWN
            }
            ChatMessage(sender, message.text)
        }
    }
    ChatSignals(messages) { step ->
        val goal = step.goal()
        if (goal != null && goal != state.goal) {
            TextButton(onClick = { onGoalChange(goal) }, modifier = Modifier.testTag(ReplyScreenTags.USE_GOAL)) {
                Text(stringResource(R.string.reply_use_goal, stringResource(goal.labelRes())))
            }
        }
    }
}

/** The goal that writes this next step, or null when the step is to write nothing. */
private fun NextStep.goal(): ReplyGoal? = when (this) {
    NextStep.SUGGEST_A_DATE -> ReplyGoal.ASK_THEM_OUT
    NextStep.CONFIRM_THE_PLAN -> ReplyGoal.MAKE_PLANS
    NextStep.ANSWER_THEIR_QUESTION, NextStep.ASK_A_QUESTION, NextStep.SHARE_SOMETHING, NextStep.CHECK_IN_LATER -> ReplyGoal.KEEP_IT_GOING
    NextStep.GIVE_SPACE -> null
}

/** When he's free this week, so an invitation can offer a real time. Android asks before the calendar is read. */
@Composable
private fun FreeTimes(state: ReplyUiState, onUse: () -> Unit, onDenied: () -> Unit, onRemove: (Int) -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onUse() else onDenied() }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val times = state.freeTimes
        if (times == null) {
            OutlinedButton(
                onClick = {
                    val allowed = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                    if (allowed) onUse() else permission.launch(Manifest.permission.READ_CALENDAR)
                },
                modifier = Modifier.testTag(ReplyScreenTags.FREE_TIMES),
            ) {
                Text(stringResource(R.string.reply_free_times))
            }
            Text(
                text = stringResource(if (state.calendarFailed) R.string.reply_free_times_failed else R.string.reply_free_times_note),
                style = MaterialTheme.typography.bodySmall,
                color = if (state.calendarFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(stringResource(R.string.reply_free_times_title), style = MaterialTheme.typography.titleSmall)
            if (times.isEmpty()) Text(stringResource(R.string.reply_free_times_none), style = MaterialTheme.typography.bodyMedium)
            times.forEachIndexed { index, time ->
                val words = time.inWords()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(words, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onRemove(index) }) {
                        Icon(
                            painter = painterResource(R.drawable.reply_ic_close),
                            contentDescription = stringResource(R.string.reply_profile_remove, words),
                        )
                    }
                }
            }
        }
    }
}

/** Lines of a profile shown before Show all: enough to check it, without pushing the buttons far down. */
private const val PROFILE_LINES = 6

/** What the other person's profile says, to write first messages about. He can leave any of it out. */
@Composable
private fun TheirProfile(state: ReplyUiState, onRemove: (Int) -> Unit, onTextIsChat: () -> Unit) {
    var showAll by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.PROFILE),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.reply_profile_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.reply_profile_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val shown = if (showAll) state.profile else state.profile.take(PROFILE_LINES)
        shown.forEachIndexed { index, line ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                IconButton(
                    onClick = { onRemove(index) },
                    enabled = state.canSend,
                    modifier = Modifier.testTag(ReplyScreenTags.removeProfileLine(index)),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.reply_ic_close),
                        contentDescription = stringResource(R.string.reply_profile_remove, line),
                    )
                }
            }
        }
        if (shown.size < state.profile.size) {
            TextButton(onClick = { showAll = true }, modifier = Modifier.testTag(ReplyScreenTags.PROFILE_SHOW_ALL)) {
                Text(stringResource(R.string.reply_profile_show_all, state.profile.size))
            }
        }
        if (state.textIsProfile) {
            TextButton(
                onClick = onTextIsChat,
                enabled = state.canSend,
                modifier = Modifier.testTag(ReplyScreenTags.TEXT_IS_CHAT),
            ) {
                Text(stringResource(R.string.reply_text_is_chat))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(index: Int, message: ChatBubble, canRemove: Boolean, onSwitchSpeaker: (Int) -> Unit, onRemove: (Int) -> Unit) {
    val speaker = message.speaker
    val colors = MaterialTheme.colorScheme
    // The corner nearest the sender's side is tighter, as in chat apps.
    val shape = when (speaker) {
        Speaker.ME -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp)
        Speaker.THEM -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 16.dp)
        null -> RoundedCornerShape(16.dp)
    }
    val background = when (speaker) {
        Speaker.ME -> colors.primaryContainer
        Speaker.THEM -> colors.surfaceContainerHighest
        null -> colors.surface
    }
    val content = when (speaker) {
        Speaker.ME -> colors.onPrimaryContainer
        else -> colors.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Touch and hold removes a stray message; TalkBack offers it as an action of its own.
            .combinedClickable(
                onClickLabel = stringResource(R.string.reply_switch_speaker),
                onLongClickLabel = stringResource(R.string.reply_remove_message),
                onLongClick = if (canRemove) ({ onRemove(index) }) else null,
                onClick = { onSwitchSpeaker(index) },
            )
            .testTag(ReplyScreenTags.message(index))
            .padding(vertical = 2.dp),
        horizontalArrangement = when (speaker) {
            Speaker.ME -> Arrangement.End
            Speaker.THEM -> Arrangement.Start
            null -> Arrangement.Center
        },
    ) {
        Column(
            modifier = Modifier
                .padding(start = if (speaker == Speaker.ME) 40.dp else 0.dp, end = if (speaker == Speaker.THEM) 40.dp else 0.dp)
                .clip(shape)
                .background(background)
                .then(if (speaker == null) Modifier.border(1.dp, colors.outline, shape) else Modifier)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val who = stringResource(
                when (speaker) {
                    Speaker.ME -> R.string.reply_speaker_me
                    Speaker.THEM -> R.string.reply_speaker_them
                    null -> R.string.reply_speaker_unknown
                },
            )
            Text(
                // With the username it was shown under, when the chat came from a website (issue #61).
                text = message.author?.let { stringResource(R.string.reply_speaker_with_author, who, it) } ?: who,
                style = MaterialTheme.typography.labelSmall,
                color = if (speaker == Speaker.ME) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
            Text(text = message.text, style = MaterialTheme.typography.bodyMedium, color = content, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** How much heat the replies carry (owner request, 2026-12-27), and what each choice does. */
@Composable
internal fun Spice(state: ReplyUiState, onChange: (ReplySpice) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChoiceGroup(R.string.reply_spice_title, ReplySpice.entries, state.spice, { it.labelRes() }, onChange, ReplyScreenTags::spice)
        val note = when {
            state.spiceUsed < state.spice -> R.string.reply_spice_note_first
            state.spice == ReplySpice.WARM_UP -> R.string.reply_spice_note_warm_up
            state.spice == ReplySpice.HOT -> R.string.reply_spice_note_hot
            else -> R.string.reply_spice_note_off
        }
        Text(
            text = stringResource(note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(ReplyScreenTags.SPICE_NOTE),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceGroup(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
    tag: ((T) -> String)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(stringResource(label(option))) },
                    modifier = if (tag != null) Modifier.testTag(tag(option)) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun Results(
    state: ReplyUiState,
    showEmptyHint: Boolean,
    modifier: Modifier,
    onOpenSettings: () -> Unit,
    onRefreshIdeas: () -> Unit,
    onMakeSpicier: () -> Unit,
    onCopy: (Int, String) -> Unit,
    onCopyAndGoBack: ((Int, String) -> Unit)?,
    onEditIdea: (Int) -> Unit,
    onUseWithKeyboard: (Int) -> Unit,
    onOpenKeyboardList: () -> Unit,
    onSaveLearnedFact: (Int) -> Unit,
    onDismissLearnedFact: (Int) -> Unit,
    onDismissSuggestionTip: (Int, ReplyTipKind) -> Unit,
) {
    val outcome = state.outcome
    when {
        state.isLoading -> Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
            // Senders are worked out first when some aren't known, then the ideas are written.
            val loadingText = when {
                state.work == ChatWork.SORTING_SENDERS -> R.string.reply_sorting_senders
                state.isOpenerMode -> R.string.reply_loading_openers
                else -> R.string.reply_loading
            }
            Text(stringResource(loadingText))
        }

        outcome is ReplyOutcome.Suggestions -> Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.ideasAreStale) {
                StaleIdeasBanner(onRefresh = onRefreshIdeas, canSend = state.canAsk)
            }
            val insteadOf = outcome.insteadOf
            if (insteadOf != null) {
                GeminiInstead(insteadOf, onOpenSettings)
            } else if (state.canChooseWriter) {
                Text(
                    text = stringResource(R.string.reply_written_by, outcome.writer.displayName()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag(ReplyScreenTags.WRITTEN_BY),
                )
            }
            SuggestionList(
                suggestions = outcome.suggestions,
                suggestionTips = state.suggestionTips,
                copiedIndex = state.copiedIndex,
                savedForKeyboardIndex = state.savedForKeyboardIndex,
                keyboardReadiness = state.keyboardReadiness,
                onCopy = onCopy,
                onCopyAndGoBack = onCopyAndGoBack,
                onEditIdea = onEditIdea,
                tucked = state.tucked,
                onUseWithKeyboard = onUseWithKeyboard,
                onOpenKeyboardList = onOpenKeyboardList,
                onOpenSettings = onOpenSettings,
                onDismissSuggestionTip = onDismissSuggestionTip,
            )
            if (state.cooledDown) {
                Text(
                    text = stringResource(R.string.reply_cooled_down, outcome.writer.displayName()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(ReplyScreenTags.COOLED_DOWN),
                )
            }
            if (state.canMakeSpicier) {
                OutlinedButton(onClick = onMakeSpicier, modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.MAKE_SPICIER)) {
                    Text(stringResource(R.string.reply_make_spicier))
                }
            }
            val person = state.selectedPerson
            if (person != null && state.learnedFacts.isNotEmpty()) {
                LearnedFactsSection(
                    personName = person.displayName,
                    items = state.learnedFacts,
                    onSave = onSaveLearnedFact,
                    onDismiss = onDismissLearnedFact,
                )
            }
        }

        outcome != null -> Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                // Cooler ones were tried too, so turning Spice down wouldn't help.
                text = problemText(outcome, state.writer),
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
        showEmptyHint && !state.waitsForPerson -> Text(
            text = stringResource(R.string.reply_suggestions_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(ReplyScreenTags.SUGGESTIONS_HINT),
        )
    }
}

/** What went wrong, in plain words. [rewriting]: with a message of his own. */
@Composable
private fun problemText(outcome: ReplyOutcome, writer: Writer, rewriting: Boolean = false): String = when (outcome) {
    ReplyOutcome.NoKey -> stringResource(R.string.reply_problem_no_key)
    ReplyOutcome.KeyUnreadable -> stringResource(R.string.reply_problem_key_unreadable)
    ReplyOutcome.KeyRejected -> stringResource(R.string.reply_problem_key_rejected)
    is ReplyOutcome.DailyLimitReached ->
        pluralStringResource(R.plurals.reply_problem_daily_limit, outcome.limit, outcome.limit)
    ReplyOutcome.QuotaExhausted -> stringResource(R.string.reply_problem_quota)
    ReplyOutcome.NoConnection -> stringResource(R.string.reply_problem_no_connection, writer.displayName())
    ReplyOutcome.NeedsUpdate -> stringResource(R.string.reply_problem_needs_update)
    ReplyOutcome.Blocked ->
        stringResource(if (rewriting) R.string.reply_problem_blocked_rewrite else R.string.reply_problem_blocked, writer.displayName())
    ReplyOutcome.Under18 -> stringResource(R.string.reply_problem_under_18)
    ReplyOutcome.Unavailable -> stringResource(R.string.reply_problem_unavailable)
    is ReplyOutcome.BothFailed -> "${chatGptProblemText(outcome.chatGpt)} ${problemText(outcome.gemini, Writer.GEMINI, rewriting)}"
    // Suggestions aren't a problem; Results shows them instead.
    is ReplyOutcome.Suggestions -> ""
}

/** Why ChatGPT didn't write these. */
@Composable
private fun chatGptProblemText(problem: ChatGptProblem): String = stringResource(
    when (problem) {
        ChatGptProblem.LIMIT_REACHED -> R.string.reply_chatgpt_limit
        ChatGptProblem.SIGN_IN_AGAIN, ChatGptProblem.NOT_SIGNED_IN -> R.string.reply_chatgpt_sign_in
        ChatGptProblem.NO_PLAN_USE -> R.string.reply_chatgpt_no_plan
        ChatGptProblem.NEEDS_UPDATE -> R.string.reply_chatgpt_needs_update
        ChatGptProblem.UNAVAILABLE, ChatGptProblem.NO_CONNECTION -> R.string.reply_chatgpt_unavailable
    },
)

/** He chose ChatGPT, and Gemini wrote these: why, and the way to Settings when that puts it right. */
@Composable
internal fun GeminiInstead(problem: ChatGptProblem, onOpenSettings: () -> Unit) {
    Column {
        Text(
            text = stringResource(R.string.reply_gemini_instead, chatGptProblemText(problem)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(ReplyScreenTags.GEMINI_INSTEAD),
        )
        if (problem.settingsCanFix) {
            TextButton(onClick = onOpenSettings, modifier = Modifier.testTag(ReplyScreenTags.WRITER_SETTINGS)) {
                Text(stringResource(R.string.reply_open_settings))
            }
        }
    }
}

private val ChatGptProblem.settingsCanFix: Boolean
    get() = this == ChatGptProblem.SIGN_IN_AGAIN || this == ChatGptProblem.NOT_SIGNED_IN || this == ChatGptProblem.NO_PLAN_USE

/** Gemini or ChatGPT, once he has connected his ChatGPT in Settings. */
@Composable
internal fun WriterChoices(writer: Writer, onChange: (Writer) -> Unit) =
    ChoiceGroup(R.string.reply_writer_title, listOf(Writer.CHATGPT, Writer.GEMINI), writer, { it.nameRes() }, onChange, ReplyScreenTags::writer)

@StringRes
private fun Writer.nameRes(): Int = when (this) {
    Writer.GEMINI -> R.string.reply_writer_gemini
    Writer.CHATGPT -> R.string.reply_writer_chatgpt
}

@Composable
internal fun Writer.displayName(): String = stringResource(nameRes())

/** Problems the owner fixes in Settings: the key, or the daily limit. */
private fun ReplyOutcome.settingsCanFix(): Boolean = when (this) {
    ReplyOutcome.NoKey, ReplyOutcome.KeyUnreadable, ReplyOutcome.KeyRejected, is ReplyOutcome.DailyLimitReached -> true
    is ReplyOutcome.BothFailed -> chatGpt.settingsCanFix || gemini.settingsCanFix()
    else -> false
}

@Composable
private fun SuggestionList(
    suggestions: List<ReplySuggestion>,
    suggestionTips: Map<Int, List<ReplyTip>>,
    copiedIndex: Int?,
    savedForKeyboardIndex: Int?,
    keyboardReadiness: KeyboardReadiness,
    onCopy: (Int, String) -> Unit,
    onCopyAndGoBack: ((Int, String) -> Unit)?,
    onEditIdea: (Int) -> Unit,
    tucked: Boolean,
    onUseWithKeyboard: (Int) -> Unit,
    onOpenKeyboardList: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissSuggestionTip: (Int, ReplyTipKind) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        suggestions.forEachIndexed { index, suggestion ->
            SuggestionCard(
                index = index,
                suggestion = suggestion,
                tips = suggestionTips[index].orEmpty(),
                copied = copiedIndex == index,
                savedForKeyboard = savedForKeyboardIndex == index,
                keyboardReadiness = keyboardReadiness,
                onCopy = { onCopy(index, suggestion.text) },
                onCopyAndGoBack = onCopyAndGoBack?.let { back -> { back(index, suggestion.text) } },
                onEdit = { onEditIdea(index) },
                // Ideas that came by themselves for a chat all wait in the keyboard already.
                onUseWithKeyboard = { onUseWithKeyboard(index) }.takeUnless { tucked && onCopyAndGoBack != null },
                onOpenKeyboardList = onOpenKeyboardList,
                onOpenSettings = onOpenSettings,
                onDismissTip = { kind -> onDismissSuggestionTip(index, kind) },
            )
        }
        Text(
            text = stringResource(
                if (tucked && keyboardReadiness != KeyboardReadiness.TURNED_OFF) R.string.reply_never_sends_keyboard else R.string.reply_never_sends,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionCard(
    index: Int,
    suggestion: ReplySuggestion,
    tips: List<ReplyTip>,
    copied: Boolean,
    savedForKeyboard: Boolean,
    keyboardReadiness: KeyboardReadiness,
    onCopy: () -> Unit,
    onCopyAndGoBack: (() -> Unit)?,
    onEdit: () -> Unit,
    onUseWithKeyboard: (() -> Unit)?,
    onOpenKeyboardList: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismissTip: (ReplyTipKind) -> Unit,
) {
    var showWhy by remember(suggestion) { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.suggestion(index))) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tips.isEmpty()) {
                Text(suggestion.text, style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(
                    text = buildHighlightedReplyText(suggestion.text, tips),
                    style = MaterialTheme.typography.bodyLarge,
                )
                SuggestionTipsSection(
                    suggestionIndex = index,
                    tips = tips,
                    onDismiss = onDismissTip,
                )
            }
            val why = suggestion.why
            if (why != null && showWhy) {
                Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val copyText = stringResource(if (copied) R.string.reply_copied else R.string.reply_copy)
            if (onCopyAndGoBack != null) {
                Button(onClick = onCopyAndGoBack, modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.copyAndGoBack(index))) {
                    Text(stringResource(R.string.reply_copy_and_go_back))
                }
            } else {
                Button(onClick = onCopy, modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.copy(index))) { Text(copyText) }
            }
            // One gold button per idea; the rest are quieter and fit on one line of the cover screen.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onCopyAndGoBack != null) {
                    TextButton(onClick = onCopy, modifier = Modifier.testTag(ReplyScreenTags.copy(index))) { Text(copyText) }
                }
                TextButton(onClick = onEdit, modifier = Modifier.testTag(ReplyScreenTags.edit(index))) {
                    Text(stringResource(R.string.reply_use_rewrite))
                }
                if (why != null) {
                    TextButton(onClick = { showWhy = !showWhy }, modifier = Modifier.testTag(ReplyScreenTags.why(index))) {
                        Text(stringResource(if (showWhy) R.string.reply_why_hide else R.string.reply_why_show))
                    }
                }
                if (onUseWithKeyboard != null) {
                    TextButton(onClick = onUseWithKeyboard, modifier = Modifier.testTag(ReplyScreenTags.useWithKeyboard(index))) {
                        Text(stringResource(if (savedForKeyboard) R.string.reply_keyboard_ready else R.string.reply_use_with_keyboard))
                    }
                }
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

@StringRes
internal fun ReplyGoal.labelRes(): Int = when (this) {
    ReplyGoal.KEEP_IT_GOING -> R.string.reply_goal_keep_it_going
    ReplyGoal.ASK_THEM_OUT -> R.string.reply_goal_ask_them_out
    ReplyGoal.MAKE_PLANS -> R.string.reply_goal_make_plans
    ReplyGoal.FLIRT -> R.string.reply_goal_flirt
    ReplyGoal.CLARIFY -> R.string.reply_goal_clarify
    ReplyGoal.SMOOTH_THINGS_OVER -> R.string.reply_goal_smooth_things_over
    ReplyGoal.END_KINDLY -> R.string.reply_goal_end_kindly
}

@StringRes
internal fun ReplySpice.labelRes(): Int = when (this) {
    ReplySpice.OFF -> R.string.reply_spice_off
    ReplySpice.WARM_UP -> R.string.reply_spice_warm_up
    ReplySpice.HOT -> R.string.reply_spice_hot
}

@StringRes
internal fun ReplyTone.labelRes(): Int = when (this) {
    ReplyTone.PLAYFUL -> R.string.reply_tone_playful
    ReplyTone.WARM -> R.string.reply_tone_warm
    ReplyTone.CONFIDENT -> R.string.reply_tone_confident
    ReplyTone.DIRECT -> R.string.reply_tone_direct
    ReplyTone.CALM -> R.string.reply_tone_calm
    ReplyTone.CASUAL -> R.string.reply_tone_casual
    ReplyTone.FUNNY -> R.string.reply_tone_funny
    ReplyTone.ROMANTIC -> R.string.reply_tone_romantic
    ReplyTone.THOUGHTFUL -> R.string.reply_tone_thoughtful
    ReplyTone.CUSTOM -> R.string.reply_tone_custom
}
