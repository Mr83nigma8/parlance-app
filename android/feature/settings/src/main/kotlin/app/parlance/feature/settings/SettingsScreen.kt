@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.parlance.feature.settings

import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.core.common.OwnUsername
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.KeyTestResult
import app.parlance.feature.assist.canOfferBubbleTile
import app.parlance.feature.assist.offerBubbleTile
import app.parlance.feature.assist.openAppInfo
import app.parlance.feature.assist.openAppearOnTopSettings
import app.parlance.feature.assist.openScreenReadingSettings
import app.parlance.feature.keyboard.openKeyboardList

/** Test tags for the Settings screen's controls, used by UI tests here and in the app. */
object SettingsScreenTags {
    /** The button that opens Settings from other screens. */
    const val OPEN = "settings_open"

    /** The single scrolling column on narrow windows, such as the Galaxy Z Fold8's cover screen. */
    const val ONE_PANE = "settings_one_pane"

    /** The first pane on wide windows, such as the inner screen: the API key. */
    const val KEY_PANE = "settings_key_pane"

    /** The second pane on wide windows: the daily limit, Parlance Keyboard, the bubble and privacy. */
    const val USAGE_PANE = "settings_usage_pane"

    const val KEY_STATUS = "settings_key_status"
    const val KEY_INPUT = "settings_key_input"
    const val PASTE_KEY = "settings_paste_key"
    const val SAVE_KEY = "settings_save_key"
    const val CANCEL_REPLACE = "settings_cancel_replace"
    const val KEY_PROBLEM = "settings_key_problem"
    const val REPLACE_KEY = "settings_replace_key"
    const val REMOVE_KEY = "settings_remove_key"
    const val CONFIRM_REMOVE = "settings_confirm_remove"
    const val TEST_KEY = "settings_test_key"
    const val TEST_RESULT = "settings_test_result"
    const val USAGE = "settings_usage"
    const val LIMIT_INPUT = "settings_limit_input"
    const val SAVE_LIMIT = "settings_save_limit"
    const val LIMIT_MESSAGE = "settings_limit_message"
    const val PRIVACY = "settings_privacy"

    /** Parlance Keyboard's section: whether it's on, and the main keyboard. */
    const val KEYBOARD = "settings_keyboard"
    const val KEYBOARD_STATUS = "settings_keyboard_status"
    const val OPEN_KEYBOARD_LIST = "settings_open_keyboard_list"
    const val MAIN_KEYBOARD_MESSAGE = "settings_main_keyboard_message"

    /** The row that chooses the keyboard [id] as the main keyboard. */
    fun mainKeyboard(id: String): String = "settings_main_keyboard_$id"

    /** Parlance Assist's section: the bubble, screen reading and "Appear on top". */
    const val ASSIST = "settings_assist"
    const val BUBBLE_SWITCH = "settings_bubble_switch"
    const val BESIDE_SWITCH = "settings_beside_switch"
    const val PICTURES_SWITCH = "settings_pictures_switch"
    const val LOCK_SWITCH = "settings_lock_switch"
    const val BUBBLE_STATUS = "settings_bubble_status"
    const val BUBBLE_TILE = "settings_bubble_tile"
    const val STRAIGHT_SWITCH = "settings_straight_switch"
    const val SCREEN_READING_STATUS = "settings_screen_reading_status"
    const val OPEN_SCREEN_READING = "settings_open_screen_reading"
    const val OPEN_APP_INFO = "settings_open_app_info"
    const val APPEAR_ON_TOP_STATUS = "settings_appear_on_top_status"
    const val OPEN_APPEAR_ON_TOP = "settings_open_appear_on_top"

    /** My usernames (issue #61): the owner's username on each site or app. */
    const val USERNAMES = "settings_usernames"
    const val USERNAMES_PROBLEM = "settings_usernames_problem"
    const val PLATFORM_INPUT = "settings_platform_input"
    const val USERNAME_INPUT = "settings_username_input"
    const val SAVE_USERNAME = "settings_save_username"
    const val CANCEL_USERNAME_EDIT = "settings_cancel_username_edit"

    /** Saved username [index]. */
    fun username(index: Int): String = "settings_username_$index"

    fun editUsername(index: Int): String = "settings_edit_username_$index"

    fun removeUsername(index: Int): String = "settings_remove_username_$index"
}

/** The gear button that opens Settings, for other screens' top bars. */
@Composable
fun OpenSettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.testTag(SettingsScreenTags.OPEN)) {
        Icon(
            painter = painterResource(R.drawable.settings_ic_settings),
            contentDescription = stringResource(R.string.settings_open),
        )
    }
}

/**
 * Settings: paste the Gemini API key once (stored encrypted on the phone), test it, replace or
 * remove it; sign in with ChatGPT and choose who writes the replies; set the daily request limit; turn
 * on Parlance Keyboard and choose the main keyboard it
 * switches back to; turn Parlance's bubble on or off and see whether screen reading and "Appear on
 * top" are allowed, with the steps to allow them; and read how Parlance's AI handles privacy.
 *
 * Narrow windows, such as the Galaxy Z Fold8's cover screen, show one column. Wide windows, such
 * as the inner screen, show the key in one pane and the limit, Parlance Keyboard, the bubble and
 * privacy in the other. Folding or unfolding switches the layout and keeps everything on the screen.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
    writer: @Composable () -> Unit = { WriterSection() },
) {
    val context = LocalContext.current
    // Back from the phone's keyboard list or its accessibility or "Appear on top" settings: check again.
    LifecycleResumeEffect(viewModel) {
        viewModel.onRefreshKeyboards()
        viewModel.onRefreshAssist()
        onPauseOrDispose {}
    }
    SettingsContent(
        state = viewModel.state,
        actions = SettingsActions(
            onBack = onBack,
            onKeyInputChange = viewModel::onKeyInputChange,
            onPasteKey = { readClipboardText(context)?.let(viewModel::onKeyInputChange) },
            onSaveKey = viewModel::onSaveKey,
            onCancelReplace = viewModel::onCancelReplace,
            onReplaceKey = viewModel::onReplaceKey,
            onRemoveKey = viewModel::onRemoveKey,
            onConfirmRemove = viewModel::onConfirmRemove,
            onDismissRemove = viewModel::onDismissRemove,
            onTestKey = viewModel::onTestKey,
            onLimitInputChange = viewModel::onLimitInputChange,
            onSaveLimit = viewModel::onSaveLimit,
            onOpenKeyboardList = { openKeyboardList(context) },
            onChooseMainKeyboard = viewModel::onChooseMainKeyboard,
            onBubbleOnChange = viewModel::onBubbleOnChange,
            onOpensBesideChange = viewModel::onOpensBesideChange,
            onTakesPicturesChange = viewModel::onTakesPicturesChange,
            onGoesStraightToIdeasChange = viewModel::onGoesStraightToIdeasChange,
            onOpenScreenReading = { openScreenReadingSettings(context) },
            onLockChange = viewModel::onLockChange,
            onOpenAppInfo = { openAppInfo(context) },
            onOpenAppearOnTop = { openAppearOnTopSettings(context) },
            onPlatformInputChange = viewModel::onPlatformInputChange,
            onUsernameInputChange = viewModel::onUsernameInputChange,
            onSaveUsername = viewModel::onSaveUsername,
            onEditUsername = viewModel::onEditUsername,
            onCancelUsernameEdit = viewModel::onCancelUsernameEdit,
            onRemoveUsername = viewModel::onRemoveUsername,
        ),
        writer = writer,
        paneLayout = currentPaneLayout(),
        modifier = modifier,
    )
}

/** What the screen's controls do. */
private class SettingsActions(
    val onBack: () -> Unit,
    val onKeyInputChange: (String) -> Unit,
    val onPasteKey: () -> Unit,
    val onSaveKey: () -> Unit,
    val onCancelReplace: () -> Unit,
    val onReplaceKey: () -> Unit,
    val onRemoveKey: () -> Unit,
    val onConfirmRemove: () -> Unit,
    val onDismissRemove: () -> Unit,
    val onTestKey: () -> Unit,
    val onLimitInputChange: (String) -> Unit,
    val onSaveLimit: () -> Unit,
    val onOpenKeyboardList: () -> Unit,
    val onChooseMainKeyboard: (String) -> Unit,
    val onBubbleOnChange: (Boolean) -> Unit,
    val onOpensBesideChange: (Boolean) -> Unit,
    val onTakesPicturesChange: (Boolean) -> Unit,
    val onGoesStraightToIdeasChange: (Boolean) -> Unit,
    val onOpenScreenReading: () -> Unit,
    val onLockChange: (Boolean) -> Unit,
    val onOpenAppInfo: () -> Unit,
    val onOpenAppearOnTop: () -> Unit,
    val onPlatformInputChange: (String) -> Unit,
    val onUsernameInputChange: (String) -> Unit,
    val onSaveUsername: () -> Unit,
    val onEditUsername: (Int) -> Unit,
    val onCancelUsernameEdit: () -> Unit,
    val onRemoveUsername: (Int) -> Unit,
)

@Composable
private fun SettingsContent(
    state: SettingsUiState,
    actions: SettingsActions,
    writer: @Composable () -> Unit,
    paneLayout: PaneLayout,
    modifier: Modifier = Modifier,
) {
    // Safe drawing includes the on-screen keyboard, so the panes end above it.
    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(onBack = actions.onBack)
        AdaptivePanes(
            paneLayout = paneLayout,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onePaneModifier = Modifier.testTag(SettingsScreenTags.ONE_PANE),
            firstPaneModifier = Modifier.testTag(SettingsScreenTags.KEY_PANE),
            secondPaneModifier = Modifier.testTag(SettingsScreenTags.USAGE_PANE),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            spacing = 24.dp,
            first = {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    KeySection(state, actions)
                    writer()
                }
            },
            second = {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    LimitSection(state, actions)
                    KeyboardSection(state.keyboard, actions)
                    AssistSection(state.assist, actions)
                    UsernamesSection(state.usernames, actions)
                    LockSection(state.lock, actions.onLockChange)
                    PrivacySection()
                }
            },
        )
    }
    if (state.confirmingRemove) {
        AlertDialog(
            onDismissRequest = actions.onDismissRemove,
            title = { Text(stringResource(R.string.settings_remove_title)) },
            text = { Text(stringResource(R.string.settings_remove_text)) },
            confirmButton = {
                TextButton(onClick = actions.onConfirmRemove, modifier = Modifier.testTag(SettingsScreenTags.CONFIRM_REMOVE)) {
                    Text(stringResource(R.string.settings_remove_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissRemove) {
                    Text(stringResource(R.string.settings_remove_cancel))
                }
            },
        )
    }
}

@Composable
private fun TopBar(onBack: () -> Unit) {
    app.parlance.core.designsystem.header.ScreenHeader(
        title = stringResource(R.string.settings_title),
        onBack = onBack,
        backDescription = stringResource(R.string.settings_back),
    )
}

@Composable
private fun KeySection(state: SettingsUiState, actions: SettingsActions) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings_key_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_key_explainer), style = MaterialTheme.typography.bodyMedium)
        when (val key = state.key) {
            KeyStatus.Loading -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
            KeyStatus.Missing -> StatusText(stringResource(R.string.settings_key_missing))
            KeyStatus.Unreadable -> {
                StatusText(stringResource(R.string.settings_key_unreadable), isProblem = true)
                OutlinedButton(onClick = actions.onRemoveKey, modifier = Modifier.testTag(SettingsScreenTags.REMOVE_KEY)) {
                    Text(stringResource(R.string.settings_key_remove))
                }
            }
            is KeyStatus.Saved -> SavedKey(key, state, actions)
        }
        if (state.showKeyInput) KeyInput(state, actions)
    }
}

@Composable
private fun StatusText(text: String, isProblem: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag(SettingsScreenTags.KEY_STATUS),
    )
}

@Composable
private fun SavedKey(key: KeyStatus.Saved, state: SettingsUiState, actions: SettingsActions) {
    StatusText(stringResource(R.string.settings_key_saved, key.lastFour))
    Text(
        text = stringResource(R.string.settings_key_stored_safely),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (state.showKeyInput) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = actions.onReplaceKey, modifier = Modifier.testTag(SettingsScreenTags.REPLACE_KEY)) {
            Text(stringResource(R.string.settings_key_replace))
        }
        OutlinedButton(onClick = actions.onRemoveKey, modifier = Modifier.testTag(SettingsScreenTags.REMOVE_KEY)) {
            Text(stringResource(R.string.settings_key_remove))
        }
    }
    Button(
        onClick = actions.onTestKey,
        enabled = !state.testing,
        modifier = Modifier.fillMaxWidth().testTag(SettingsScreenTags.TEST_KEY),
    ) {
        Text(stringResource(R.string.settings_key_test))
    }
    if (state.testing) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
            Text(stringResource(R.string.settings_key_testing))
        }
    }
    state.testResult?.let { result ->
        Text(
            text = testResultText(result),
            style = MaterialTheme.typography.bodyLarge,
            color = if (result == KeyTestResult.Works) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(SettingsScreenTags.TEST_RESULT),
        )
    }
}

@Composable
private fun KeyInput(state: SettingsUiState, actions: SettingsActions) {
    // A password field: the key is hidden on screen, and keyboards don't learn or suggest it.
    OutlinedTextField(
        value = state.keyInput,
        onValueChange = actions.onKeyInputChange,
        label = { Text(stringResource(R.string.settings_key_label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        isError = state.keyInputInvalid,
        modifier = Modifier.fillMaxWidth().testTag(SettingsScreenTags.KEY_INPUT),
    )
    if (state.keyInputInvalid || state.saveFailed) {
        Text(
            text = stringResource(if (state.keyInputInvalid) R.string.settings_key_invalid else R.string.settings_key_save_failed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(SettingsScreenTags.KEY_PROBLEM),
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = actions.onPasteKey, modifier = Modifier.testTag(SettingsScreenTags.PASTE_KEY)) {
            Text(stringResource(R.string.settings_key_paste))
        }
        Button(
            onClick = actions.onSaveKey,
            enabled = state.canSaveKey,
            modifier = Modifier.testTag(SettingsScreenTags.SAVE_KEY),
        ) {
            Text(stringResource(R.string.settings_key_save))
        }
        if (state.key is KeyStatus.Saved) {
            TextButton(onClick = actions.onCancelReplace, modifier = Modifier.testTag(SettingsScreenTags.CANCEL_REPLACE)) {
                Text(stringResource(R.string.settings_key_cancel))
            }
        }
    }
}

@Composable
private fun LimitSection(state: SettingsUiState, actions: SettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings_limit_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(R.string.settings_limit_used, state.usage.used, state.usage.limit),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag(SettingsScreenTags.USAGE),
        )
        Text(stringResource(R.string.settings_limit_explainer), style = MaterialTheme.typography.bodyMedium)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.limitInput,
                onValueChange = actions.onLimitInputChange,
                label = { Text(stringResource(R.string.settings_limit_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                isError = state.limitInvalid,
                modifier = Modifier.fillMaxWidth().testTag(SettingsScreenTags.LIMIT_INPUT),
            )
            Button(onClick = actions.onSaveLimit, modifier = Modifier.testTag(SettingsScreenTags.SAVE_LIMIT)) {
                Text(stringResource(R.string.settings_limit_save))
            }
        }
        if (state.limitInvalid || state.limitSaved) {
            Text(
                text = if (state.limitInvalid) {
                    stringResource(R.string.settings_limit_invalid, DailyRequestCap.MIN_LIMIT, DailyRequestCap.MAX_LIMIT)
                } else {
                    stringResource(R.string.settings_limit_saved)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.limitInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(SettingsScreenTags.LIMIT_MESSAGE),
            )
        }
    }
}

@Composable
private fun KeyboardSection(keyboard: KeyboardSettings, actions: SettingsActions) {
    Column(
        modifier = Modifier.testTag(SettingsScreenTags.KEYBOARD),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_keyboard_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(if (keyboard.parlanceKeyboardOn) R.string.settings_keyboard_on else R.string.settings_keyboard_off),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag(SettingsScreenTags.KEYBOARD_STATUS),
        )
        if (!keyboard.parlanceKeyboardOn) {
            OutlinedButton(
                onClick = actions.onOpenKeyboardList,
                modifier = Modifier.testTag(SettingsScreenTags.OPEN_KEYBOARD_LIST),
            ) {
                Text(stringResource(R.string.settings_keyboard_open_list))
            }
        }
        Text(stringResource(R.string.settings_main_keyboard_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.settings_main_keyboard_explainer), style = MaterialTheme.typography.bodyMedium)
        val problem = when {
            keyboard.choices.isEmpty() -> R.string.settings_main_keyboard_none
            keyboard.mainKeyboardTurnedOff -> R.string.settings_main_keyboard_turned_off
            else -> null
        }
        if (problem != null) {
            Text(
                text = stringResource(problem),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(SettingsScreenTags.MAIN_KEYBOARD_MESSAGE),
            )
        }
        Column(modifier = Modifier.selectableGroup()) {
            keyboard.choices.forEach { choice ->
                val selected = choice.id == keyboard.mainKeyboardId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { actions.onChooseMainKeyboard(choice.id) })
                        .heightIn(min = 48.dp)
                        .padding(vertical = 8.dp)
                        .testTag(SettingsScreenTags.mainKeyboard(choice.id)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(
                        text = choice.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistSection(assist: AssistSettings, actions: SettingsActions) {
    Column(
        modifier = Modifier.testTag(SettingsScreenTags.ASSIST),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_assist_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_assist_explainer), style = MaterialTheme.typography.bodyMedium)
        SwitchRow(R.string.settings_assist_bubble_switch, assist.bubbleOn, actions.onBubbleOnChange, SettingsScreenTags.BUBBLE_SWITCH)
        Text(
            text = stringResource(
                when {
                    !assist.bubbleOn -> R.string.settings_assist_bubble_off
                    !assist.canAppearOnTop -> R.string.settings_assist_bubble_needs_top
                    else -> R.string.settings_assist_bubble_on
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(SettingsScreenTags.BUBBLE_STATUS),
        )
        if (canOfferBubbleTile()) {
            val context = LocalContext.current
            TextButton(onClick = { offerBubbleTile(context) }, modifier = Modifier.testTag(SettingsScreenTags.BUBBLE_TILE)) {
                Text(stringResource(R.string.settings_assist_tile))
            }
        }
        SwitchRow(R.string.settings_assist_pictures_switch, assist.takesPictures, actions.onTakesPicturesChange, SettingsScreenTags.PICTURES_SWITCH)
        Text(
            text = stringResource(if (assist.takesPictures) R.string.settings_assist_pictures_on else R.string.settings_assist_pictures_off),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (assist.takesPictures) {
            SwitchRow(R.string.settings_assist_straight_switch, assist.goesStraightToIdeas, actions.onGoesStraightToIdeasChange, SettingsScreenTags.STRAIGHT_SWITCH)
            Text(
                text = stringResource(if (assist.goesStraightToIdeas) R.string.settings_assist_straight_on else R.string.settings_assist_straight_off),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SwitchRow(R.string.settings_assist_beside_switch, assist.opensBesideChat, actions.onOpensBesideChange, SettingsScreenTags.BESIDE_SWITCH)
        Text(stringResource(R.string.settings_assist_beside_note), style = MaterialTheme.typography.bodyMedium)

        Text(stringResource(R.string.settings_assist_reading_title), style = MaterialTheme.typography.titleSmall)
        Text(
            text = stringResource(if (assist.screenReadingOn) R.string.settings_assist_reading_on else R.string.settings_assist_reading_off),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag(SettingsScreenTags.SCREEN_READING_STATUS),
        )
        if (!assist.screenReadingOn) {
            Text(stringResource(R.string.settings_assist_reading_steps), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = actions.onOpenScreenReading, modifier = Modifier.testTag(SettingsScreenTags.OPEN_SCREEN_READING)) {
                Text(stringResource(R.string.settings_assist_open_reading))
            }
            Text(stringResource(R.string.settings_assist_restricted_steps), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = actions.onOpenAppInfo, modifier = Modifier.testTag(SettingsScreenTags.OPEN_APP_INFO)) {
                Text(stringResource(R.string.settings_assist_open_app_info))
            }
        }

        Text(stringResource(R.string.settings_assist_top_title), style = MaterialTheme.typography.titleSmall)
        Text(
            text = stringResource(if (assist.canAppearOnTop) R.string.settings_assist_top_allowed else R.string.settings_assist_top_not_allowed),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag(SettingsScreenTags.APPEAR_ON_TOP_STATUS),
        )
        if (!assist.canAppearOnTop) {
            Text(stringResource(R.string.settings_assist_top_steps), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = actions.onOpenAppearOnTop, modifier = Modifier.testTag(SettingsScreenTags.OPEN_APPEAR_ON_TOP)) {
                Text(stringResource(R.string.settings_assist_open_top))
            }
        }
    }
}

@Composable
private fun SwitchRow(@StringRes text: Int, on: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = stringResource(text), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}

/** The optional lock on the whole app. Turning it on asks for the fingerprint at once. */
@Composable
private fun LockSection(lock: LockSettings, onChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings_lock_title), style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = lock.on, enabled = lock.possible || lock.on, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 48.dp)
                .padding(vertical = 4.dp)
                .testTag(SettingsScreenTags.LOCK_SWITCH),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_lock_switch),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = lock.on, onCheckedChange = null, enabled = lock.possible || lock.on)
        }
        Text(
            text = stringResource(if (lock.possible) R.string.settings_lock_note else R.string.settings_lock_impossible),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * My usernames (issue #61): the owner's username on each site or app, kept encrypted on the phone.
 * The reader and Gemini's sorting use them to tell which messages are his; the reply screen's
 * That's me adds one, and here he adds, changes or removes them.
 */
@Composable
private fun UsernamesSection(usernames: UsernamesSettings, actions: SettingsActions) {
    Column(
        modifier = Modifier.testTag(SettingsScreenTags.USERNAMES),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_usernames_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_usernames_explainer), style = MaterialTheme.typography.bodyMedium)
        val saved = usernames.saved
        if (usernames.unreadable) {
            Text(
                text = stringResource(R.string.settings_usernames_unreadable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(SettingsScreenTags.USERNAMES_PROBLEM),
            )
        } else if (saved != null) {
            SavedUsernames(saved, actions)
            UsernameForm(usernames, actions)
        }
    }
}

@Composable
private fun SavedUsernames(saved: List<OwnUsername>, actions: SettingsActions) {
    if (saved.isEmpty()) {
        Text(
            text = stringResource(R.string.settings_usernames_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    saved.forEachIndexed { index, entry ->
        Row(
            modifier = Modifier.fillMaxWidth().testTag(SettingsScreenTags.username(index)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.username, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = entry.platform,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { actions.onEditUsername(index) }, modifier = Modifier.testTag(SettingsScreenTags.editUsername(index))) {
                Text(stringResource(R.string.settings_usernames_edit))
            }
            TextButton(onClick = { actions.onRemoveUsername(index) }, modifier = Modifier.testTag(SettingsScreenTags.removeUsername(index))) {
                Text(stringResource(R.string.settings_usernames_remove))
            }
        }
    }
}

@Composable
private fun UsernameForm(usernames: UsernamesSettings, actions: SettingsActions) {
    val editing = usernames.editing != null
    Text(
        text = stringResource(if (editing) R.string.settings_usernames_change_title else R.string.settings_usernames_add_title),
        style = MaterialTheme.typography.titleSmall,
    )
    OutlinedTextField(
        value = usernames.platformInput,
        onValueChange = actions.onPlatformInputChange,
        label = { Text(stringResource(R.string.settings_usernames_platform)) },
        placeholder = { Text(stringResource(R.string.settings_usernames_platform_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth().testTag(SettingsScreenTags.PLATFORM_INPUT),
    )
    OutlinedTextField(
        value = usernames.usernameInput,
        onValueChange = actions.onUsernameInputChange,
        label = { Text(stringResource(R.string.settings_usernames_username)) },
        singleLine = true,
        // A username isn't a word to learn or correct.
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        isError = usernames.inputInvalid,
        modifier = Modifier.fillMaxWidth().testTag(SettingsScreenTags.USERNAME_INPUT),
    )
    if (usernames.inputInvalid || usernames.saveFailed) {
        Text(
            text = stringResource(if (usernames.inputInvalid) R.string.settings_usernames_invalid else R.string.settings_usernames_save_failed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(SettingsScreenTags.USERNAMES_PROBLEM),
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = actions.onSaveUsername, enabled = usernames.canSave, modifier = Modifier.testTag(SettingsScreenTags.SAVE_USERNAME)) {
            Text(stringResource(if (editing) R.string.settings_usernames_save else R.string.settings_usernames_add))
        }
        if (editing) {
            TextButton(onClick = actions.onCancelUsernameEdit, modifier = Modifier.testTag(SettingsScreenTags.CANCEL_USERNAME_EDIT)) {
                Text(stringResource(R.string.settings_usernames_cancel))
            }
        }
    }
}

@Composable
private fun PrivacySection() {
    Column(
        modifier = Modifier.testTag(SettingsScreenTags.PRIVACY),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_privacy_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_privacy_sending), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.settings_privacy_screenshots), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.settings_privacy_paid_tier), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.settings_privacy_chatgpt), style = MaterialTheme.typography.bodyMedium)
        Text(
            text = stringResource(R.string.settings_privacy_billing),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What testing the key found, in plain words. */
@Composable
private fun testResultText(result: KeyTestResult): String = when (result) {
    KeyTestResult.Works -> stringResource(R.string.settings_test_works)
    KeyTestResult.NoKey -> stringResource(R.string.settings_test_no_key)
    KeyTestResult.KeyUnreadable -> stringResource(R.string.settings_test_unreadable)
    KeyTestResult.KeyRejected -> stringResource(R.string.settings_test_rejected)
    is KeyTestResult.DailyLimitReached -> pluralStringResource(R.plurals.settings_test_limit, result.limit, result.limit)
    KeyTestResult.QuotaExhausted -> stringResource(R.string.settings_test_quota)
    KeyTestResult.NoConnection -> stringResource(R.string.settings_test_no_connection)
    KeyTestResult.NeedsUpdate -> stringResource(R.string.settings_test_needs_update)
    KeyTestResult.Unavailable -> stringResource(R.string.settings_test_unavailable)
}

/** The clipboard's text, or null when it holds none. */
private fun readClipboardText(context: Context): String? {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}
