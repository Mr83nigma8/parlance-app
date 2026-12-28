package app.parlance.feature.reply

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory

/**
 * Compact header bar pinned below TopBar on both Fold8 cover and inner screens (issue #62).
 * Keeps the chosen person's name and username visible at the top at all times, shows an
 * auto-detected match for confirmation, or offers "Choose person".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonHeaderBar(
    state: ReplyUiState,
    onOpenPicker: () -> Unit,
    onClearPerson: () -> Unit,
    onToggleMaskPersonName: (Boolean) -> Unit,
    onConfirmDetected: () -> Unit,
    onDismissDetected: () -> Unit,
    onSaveThem: () -> Unit,
) {
    val smsLabel = stringResource(R.string.reply_person_platform_sms)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val person = state.selectedPerson
        if (person != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.PERSON_BANNER),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = personDisplayTitle(person.displayName, person.handles, smsLabel),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val countText = if (person.confirmedFacts.isEmpty()) {
                                stringResource(R.string.reply_person_no_details)
                            } else {
                                pluralStringResource(
                                    R.plurals.reply_person_details_count,
                                    person.confirmedFacts.size,
                                    person.confirmedFacts.size,
                                )
                            }
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        TextButton(
                            onClick = onOpenPicker,
                            modifier = Modifier.testTag(ReplyScreenTags.CHOOSE_PERSON),
                        ) {
                            Text(stringResource(R.string.reply_person_change))
                        }
                        TextButton(
                            onClick = onClearPerson,
                            modifier = Modifier.testTag(ReplyScreenTags.CLEAR_PERSON),
                        ) {
                            Text(stringResource(R.string.reply_person_clear))
                        }
                    }
                    if (!state.tucked) {
                        FilterChip(
                            selected = state.maskPersonName,
                            onClick = { onToggleMaskPersonName(!state.maskPersonName) },
                            label = { Text(stringResource(R.string.reply_person_mask_name)) },
                            modifier = Modifier.testTag(ReplyScreenTags.MASK_PERSON_TOGGLE),
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val shownName = state.theirName.takeIf { state.detectedPerson == null }
                Text(
                    text = if (shownName == null) stringResource(R.string.reply_person_prompt) else stringResource(R.string.reply_person_not_saved, shownName),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (shownName != null) {
                    TextButton(onClick = onSaveThem, modifier = Modifier.testTag(ReplyScreenTags.SAVE_THEM)) {
                        Text(stringResource(R.string.reply_person_save))
                    }
                }
                OutlinedButton(
                    onClick = onOpenPicker,
                    modifier = Modifier.testTag(ReplyScreenTags.CHOOSE_PERSON),
                ) {
                    Text(stringResource(R.string.reply_person_choose))
                }
            }
            state.detectedPerson?.let { match ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.DETECTED_PERSON),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val where = ReplyPlatforms.displayName(match.channel, smsLabel)
                        Text(
                            text = if (match.byName) {
                                stringResource(R.string.reply_person_same_name, match.displayName, where)
                            } else {
                                stringResource(R.string.reply_person_detected, match.displayName, match.matchedHandle, where)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Button(
                                onClick = onConfirmDetected,
                                modifier = Modifier.testTag(ReplyScreenTags.CONFIRM_DETECTED_PERSON),
                            ) {
                                Text(stringResource(R.string.reply_person_detected_confirm))
                            }
                            OutlinedButton(
                                onClick = onDismissDetected,
                                modifier = Modifier.testTag(ReplyScreenTags.DISMISS_DETECTED_PERSON),
                            ) {
                                Text(stringResource(R.string.reply_person_detected_dismiss))
                            }
                        }
                    }
                }
            }
        }

        state.personError?.let { error ->
            Text(
                text = stringResource(
                    when (error) {
                        PersonVaultError.LOCKED -> R.string.reply_person_vault_locked
                        PersonVaultError.UNAVAILABLE -> R.string.reply_person_vault_unavailable
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(ReplyScreenTags.PERSON_ERROR),
            )
        }
    }
}

/**
 * In-window "Who is this?" picker, Add person form, and side-by-side username confirmation step.
 * Runs inside the main window rather than a pop-up dialog so the keyboard fits on the Fold8 cover
 * screen and Robolectric never hits popup text-field layout loops.
 */
@Composable
internal fun PersonPickerView(
    step: PersonPickerStep,
    hasSelectedPerson: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onSelectPerson: (ConnectionId) -> Unit,
    onClearPerson: () -> Unit,
    onStartCreate: () -> Unit,
    onCreateNameChange: (String) -> Unit,
    onCreatePlatformChange: (ReplyPlatformChoice) -> Unit,
    onCreateHandleChange: (String) -> Unit,
    onSubmitCreate: () -> Unit,
    onConfirmCreateLink: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val titleRes = when (step) {
        is PersonPickerStep.ListPeople -> R.string.reply_person_prompt
        is PersonPickerStep.CreatePerson -> R.string.reply_create_title
        is PersonPickerStep.ConfirmLink -> R.string.reply_confirm_link_title
    }
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        app.parlance.core.designsystem.header.ScreenHeader(
            title = stringResource(titleRes),
            onBack = onBack,
            backDescription = stringResource(R.string.reply_back),
            backTag = ReplyScreenTags.PICKER_CLOSE,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = MaxContentWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (step) {
                is PersonPickerStep.ListPeople -> PeoplePickerList(
                    step = step,
                    hasSelectedPerson = hasSelectedPerson,
                    onQueryChange = onQueryChange,
                    onRetry = onRetry,
                    onSelectPerson = onSelectPerson,
                    onClearPerson = onClearPerson,
                    onStartCreate = onStartCreate,
                )
                is PersonPickerStep.CreatePerson -> QuickCreatePersonForm(
                    step = step,
                    onNameChange = onCreateNameChange,
                    onPlatformChange = onCreatePlatformChange,
                    onHandleChange = onCreateHandleChange,
                    onSubmit = onSubmitCreate,
                    onCancel = onBack,
                )
                is PersonPickerStep.ConfirmLink -> ConfirmNewLinkStep(
                    step = step,
                    onConfirm = onConfirmCreateLink,
                    onCancel = onClose,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeoplePickerList(
    step: PersonPickerStep.ListPeople,
    hasSelectedPerson: Boolean,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onSelectPerson: (ConnectionId) -> Unit,
    onClearPerson: () -> Unit,
    onStartCreate: () -> Unit,
) {
    val smsLabel = stringResource(R.string.reply_person_platform_sms)
    OutlinedTextField(
        value = step.query,
        onValueChange = onQueryChange,
        label = { Text(stringResource(R.string.reply_person_search_label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.PICKER_SEARCH),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = onStartCreate,
            modifier = Modifier.testTag(ReplyScreenTags.PICKER_ADD_PERSON),
        ) {
            Text(stringResource(R.string.reply_person_new))
        }
        if (hasSelectedPerson) {
            OutlinedButton(
                onClick = onClearPerson,
                modifier = Modifier.testTag(ReplyScreenTags.PICKER_NONE),
            ) {
                Text(stringResource(R.string.reply_person_none))
            }
        }
    }
    when {
        step.loading -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
            Text(stringResource(R.string.reply_person_loading))
        }
        step.error != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(
                    when (step.error) {
                        PersonVaultError.LOCKED -> R.string.reply_person_vault_locked
                        PersonVaultError.UNAVAILABLE -> R.string.reply_person_vault_unavailable
                    },
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedButton(onClick = onRetry, modifier = Modifier.testTag(ReplyScreenTags.PICKER_RETRY)) {
                Text(stringResource(R.string.reply_person_retry))
            }
        }
        step.people.isEmpty() -> Text(
            text = stringResource(R.string.reply_person_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        step.filtered.isEmpty() -> Text(
            text = stringResource(R.string.reply_person_no_matches),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> step.filtered.forEach { person ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectPerson(person.id) }
                    .testTag(ReplyScreenTags.personOption(person.id.value)),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = personDisplayTitle(person.displayName, person.handles, smsLabel),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (person.nicknames.isNotEmpty()) {
                        Text(
                            text = person.nicknames.joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickCreatePersonForm(
    step: PersonPickerStep.CreatePerson,
    onNameChange: (String) -> Unit,
    onPlatformChange: (ReplyPlatformChoice) -> Unit,
    onHandleChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
) {
    val smsLabel = stringResource(R.string.reply_person_platform_sms)
    Text(
        text = stringResource(R.string.reply_create_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = step.name,
        onValueChange = onNameChange,
        label = { Text(stringResource(R.string.reply_create_name_label)) },
        singleLine = true,
        enabled = !step.busy,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CREATE_NAME),
    )
    Text(stringResource(R.string.reply_create_platform_title), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ReplyPlatforms.choices.forEach { channel ->
            FilterChip(
                selected = !step.platform.other && step.platform.listed == channel,
                onClick = { onPlatformChange(ReplyPlatformChoice(listed = channel)) },
                enabled = !step.busy,
                label = { Text(ReplyPlatforms.displayName(channel, smsLabel)) },
                modifier = Modifier.testTag(ReplyScreenTags.createPlatform(channel.key)),
            )
        }
        FilterChip(
            selected = step.platform.other,
            onClick = { onPlatformChange(ReplyPlatformChoice(other = true, otherName = step.platform.otherName)) },
            enabled = !step.busy,
            label = { Text(stringResource(R.string.reply_person_platform_other)) },
            modifier = Modifier.testTag(ReplyScreenTags.CREATE_PLATFORM_OTHER),
        )
    }
    if (step.platform.other) {
        OutlinedTextField(
            value = step.platform.otherName,
            onValueChange = { onPlatformChange(step.platform.copy(other = true, otherName = it.take(60))) },
            label = { Text(stringResource(R.string.reply_create_other_platform_label)) },
            singleLine = true,
            enabled = !step.busy,
            modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CREATE_OTHER_PLATFORM),
        )
    }
    OutlinedTextField(
        value = step.handle,
        onValueChange = onHandleChange,
        label = { Text(stringResource(R.string.reply_create_handle_label)) },
        singleLine = true,
        enabled = !step.busy,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.CREATE_HANDLE),
    )
    step.error?.let { error ->
        Text(
            text = stringResource(
                when (error) {
                    CreatePersonError.NEED_NAME_OR_USERNAME -> R.string.reply_create_error_empty
                    CreatePersonError.NEED_PLATFORM -> R.string.reply_create_error_platform
                    CreatePersonError.INVALID_USERNAME -> R.string.reply_create_error_handle
                    CreatePersonError.USERNAME_TAKEN -> R.string.reply_create_error_taken
                    CreatePersonError.LOCKED -> R.string.reply_person_vault_locked
                    CreatePersonError.FAILED -> R.string.reply_create_error_failed
                },
            ),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(ReplyScreenTags.CREATE_ERROR),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = onCancel,
            enabled = !step.busy,
            modifier = Modifier.weight(1f).testTag(ReplyScreenTags.CREATE_CANCEL),
        ) {
            Text(stringResource(R.string.reply_create_cancel))
        }
        Button(
            onClick = onSubmit,
            enabled = !step.busy,
            modifier = Modifier.weight(1f).testTag(ReplyScreenTags.CREATE_SUBMIT),
        ) {
            Text(stringResource(R.string.reply_create_submit))
        }
    }
}

@Composable
private fun ConfirmNewLinkStep(
    step: PersonPickerStep.ConfirmLink,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val smsLabel = stringResource(R.string.reply_person_platform_sms)
    Text(
        text = stringResource(R.string.reply_confirm_link_hint, step.personName),
        style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Card(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.reply_confirm_link_person_label), style = MaterialTheme.typography.labelMedium)
                Text(step.personName, style = MaterialTheme.typography.titleMedium)
            }
        }
        Card(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.reply_confirm_link_handle_label), style = MaterialTheme.typography.labelMedium)
                Text(step.proposal.handle, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = ReplyPlatforms.displayName(step.proposal.channel, smsLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = onCancel,
            enabled = !step.busy,
            modifier = Modifier.weight(1f).testTag(ReplyScreenTags.CONFIRM_LINK_CANCEL),
        ) {
            Text(stringResource(R.string.reply_create_cancel))
        }
        Button(
            onClick = onConfirm,
            enabled = !step.busy,
            modifier = Modifier.weight(1f).testTag(ReplyScreenTags.CONFIRM_LINK_SUBMIT),
        ) {
            Text(stringResource(R.string.reply_confirm_link_submit))
        }
    }
}

/** Banner shown above suggestions whenever the chat, senders, person or settings changed (issue #62). */
@Composable
internal fun StaleIdeasBanner(onRefresh: () -> Unit, canSend: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.STALE_BANNER),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.reply_stale_notice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Button(
                onClick = onRefresh,
                enabled = canSend,
                modifier = Modifier.testTag(ReplyScreenTags.REFRESH_IDEAS),
            ) {
                Text(stringResource(R.string.reply_refresh_ideas))
            }
        }
    }
}

/** New details Gemini noticed in the chat, offered to save as unconfirmed suggestions in X Vault (issue #62). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LearnedFactsSection(
    personName: String,
    items: List<LearnedFactItem>,
    onSave: (Int) -> Unit,
    onDismiss: (Int) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.LEARNED_FACTS),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.reply_learned_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(R.string.reply_learned_hint, personName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        items.forEach { item ->
            Card(modifier = Modifier.fillMaxWidth().testTag(ReplyScreenTags.learnedFact(item.id))) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(item.category.replyLabelRes()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(text = item.text, style = MaterialTheme.typography.bodyMedium)
                    when (item.status) {
                        LearnedFactStatus.OFFERED, LearnedFactStatus.FAILED -> {
                            if (item.status == LearnedFactStatus.FAILED) {
                                Text(
                                    text = stringResource(R.string.reply_learned_failed),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { onSave(item.id) },
                                    modifier = Modifier.testTag(ReplyScreenTags.saveLearnedFact(item.id)),
                                ) {
                                    Text(stringResource(R.string.reply_learned_save))
                                }
                                TextButton(
                                    onClick = { onDismiss(item.id) },
                                    modifier = Modifier.testTag(ReplyScreenTags.dismissLearnedFact(item.id)),
                                ) {
                                    Text(stringResource(R.string.reply_learned_dismiss))
                                }
                            }
                        }
                        LearnedFactStatus.SAVING -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        LearnedFactStatus.SAVED -> Text(
                            text = stringResource(R.string.reply_learned_saved),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(ReplyScreenTags.savedLearnedFact(item.id)),
                        )
                        LearnedFactStatus.DISMISSED -> Unit
                    }
                }
            }
        }
    }
}

internal fun personDisplayTitle(name: String, handles: List<ChannelLink>, smsLabel: String): String {
    if (handles.isEmpty()) return name
    val formattedHandles = handles.joinToString(", ") { link ->
        "${link.handle} · ${ReplyPlatforms.displayName(link.channel, smsLabel)}"
    }
    // Avoid repeating the handle twice when a person was added by username only.
    if (handles.size == 1 && name.equals(handles.single().handle, ignoreCase = true)) {
        return "${handles.single().handle} (${ReplyPlatforms.displayName(handles.single().channel, smsLabel)})"
    }
    return "$name ($formattedHandles)"
}

@StringRes
private fun FactCategory.replyLabelRes(): Int = when (this) {
    FactCategory.NICKNAME -> R.string.reply_category_nickname
    FactCategory.BIRTHDAY -> R.string.reply_category_birthday
    FactCategory.FAVORITE_COLOR -> R.string.reply_category_favorite_color
    FactCategory.FAVORITE_FOOD -> R.string.reply_category_favorite_food
    FactCategory.FAVORITE -> R.string.reply_category_favorite
    FactCategory.INTEREST -> R.string.reply_category_interest
    FactCategory.HOBBY -> R.string.reply_category_hobby
    FactCategory.ACTIVITY -> R.string.reply_category_activity
    FactCategory.DATE_IDEA -> R.string.reply_category_date_idea
    FactCategory.EVENT -> R.string.reply_category_event
    FactCategory.PREFERENCE -> R.string.reply_category_preference
    FactCategory.GOAL -> R.string.reply_category_goal
    FactCategory.NOTE -> R.string.reply_category_note
    FactCategory.OTHER -> R.string.reply_category_other
}
