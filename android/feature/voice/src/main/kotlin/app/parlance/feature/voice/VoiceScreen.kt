package app.parlance.feature.voice

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth

/** Test tags for X Voice UI tests. */
internal object VoiceTags {
    const val BACK = "voice_back"
    const val IN_USE_BANNER = "voice_in_use_banner"
    const val NOTICE = "voice_notice"
    const val PASTE_INPUT = "voice_paste_input"
    const val LEARN_PASTED = "voice_learn_pasted"
    const val IMPORT_FILE = "voice_import_file"
    const val ADD_RECORDING = "voice_add_recording"
    const val IMPORT_CONFIRM = "voice_import_confirm"
    const val IMPORT_CANCEL = "voice_import_cancel"
    const val ADD_STYLE_BUTTON = "voice_add_style_button"
    const val NEW_STYLE_INPUT = "voice_new_style_input"
    const val NEW_STYLE_SAVE = "voice_new_style_save"
    const val SUMMARY_TEXT = "voice_summary_text"
    const val RESTORE_TRAITS = "voice_restore_traits"
    const val PAUSE_SWITCH = "voice_pause_switch"
    const val LEARN_SWITCH = "voice_learn_switch"
    const val DELETE_STYLE = "voice_delete_style"
    const val DELETE_ALL = "voice_delete_all"
    const val CONFIRM_DELETE_BUTTON = "voice_confirm_delete_button"
    const val UNREADABLE_RESET = "voice_unreadable_reset"

    fun styleTab(key: String): String = "voice_style_tab_$key"

    fun traitRow(key: VoiceTraitKey): String = "voice_trait_${key.name}"

    fun removeTrait(key: VoiceTraitKey): String = "voice_remove_trait_${key.name}"

    fun importParticipant(id: String): String = "voice_import_participant_$id"
}

/**
 * X Voice screen (issue #142): teaches Parlance how the owner writes on the phone, from pasted
 * messages or exported chat files, keeping separate styles (Dating, Friends, or custom) stored
 * encrypted in the no-backup folder.
 *
 * One column on the Galaxy Z Fold8's cover screen; two side-by-side panes from 600 dp.
 */
@Composable
fun VoiceScreen(
    onBack: () -> Unit,
    onAddRecording: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VoiceContent(
        onBack = onBack,
        onAddRecording = onAddRecording,
        viewModel = hiltViewModel(),
        modifier = modifier,
    )
}

@Composable
internal fun VoiceContent(
    onBack: () -> Unit,
    viewModel: VoiceViewModel,
    modifier: Modifier = Modifier,
    onAddRecording: () -> Unit = {},
) {
    // Back from a recording: learn from it once the styles are loaded.
    LaunchedEffect(viewModel.loaded, viewModel.busy) { viewModel.learnFromRecording() }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) viewModel.onImportFilePicked(uri)
        },
    )

    val launchFilePicker: () -> Unit = {
        try {
            filePicker.launch(
                arrayOf(
                    "text/plain",
                    "application/json",
                    "text/xml",
                    "application/xml",
                    "*/*",
                ),
            )
        } catch (_: ActivityNotFoundException) {
            viewModel.onNoFilePickerAvailable()
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            VoiceTopBar(onBack = onBack)
            if (viewModel.busy || !viewModel.loaded) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (viewModel.storageUnreadable) {
                UnreadableVoiceBanner(
                    onDeleteAll = viewModel::requestDeleteAll,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                AdaptivePanes(
                    first = {
                        InputPane(
                            viewModel = viewModel,
                            onImportFileClick = launchFilePicker,
                            onAddRecording = {
                                viewModel.onStartRecording()
                                onAddRecording()
                            },
                        )
                    },
                    second = {
                        ResultPane(viewModel = viewModel)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    onePaneModifier = Modifier.widthIn(max = MaxContentWidth),
                    contentPadding = PaddingValues(16.dp),
                    spacing = 16.dp,
                )
            }
        }
    }

    val pendingDeleteKey = viewModel.confirmDeleteStyleKey
    if (pendingDeleteKey != null) {
        val styleLabel = viewModel.styles.firstOrNull { it.key == pendingDeleteKey }?.label
            ?: VoicePresets.defaultLabelForKey(pendingDeleteKey)
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteStyle,
            title = { Text(stringResource(R.string.voice_delete_style_dialog_title, styleLabel)) },
            text = { Text(stringResource(R.string.voice_delete_style_dialog_body)) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmDeleteStyle,
                    modifier = Modifier.testTag(VoiceTags.CONFIRM_DELETE_BUTTON),
                ) {
                    Text(stringResource(R.string.voice_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteStyle) {
                    Text(stringResource(R.string.voice_cancel))
                }
            },
        )
    }

    if (viewModel.confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteAll,
            title = { Text(stringResource(R.string.voice_delete_all_dialog_title)) },
            text = { Text(stringResource(R.string.voice_delete_all_dialog_body)) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmDeleteAll,
                    modifier = Modifier.testTag(VoiceTags.CONFIRM_DELETE_BUTTON),
                ) {
                    Text(stringResource(R.string.voice_delete_all_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteAll) {
                    Text(stringResource(R.string.voice_cancel))
                }
            },
        )
    }
}

@Composable
private fun VoiceTopBar(onBack: () -> Unit) {
    app.parlance.core.designsystem.header.ScreenHeader(
        title = stringResource(R.string.voice_title),
        onBack = onBack,
        backDescription = stringResource(R.string.voice_back_description),
        backTag = VoiceTags.BACK,
    )
}

@Composable
private fun UnreadableVoiceBanner(
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.voice_unreadable_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.voice_unreadable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onDeleteAll,
                modifier = Modifier.testTag(VoiceTags.UNREADABLE_RESET),
            ) {
                Text(stringResource(R.string.voice_unreadable_reset_button))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InputPane(
    viewModel: VoiceViewModel,
    onImportFileClick: () -> Unit,
    onAddRecording: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(VoiceTags.IN_USE_BANNER),
        ) {
            Text(
                text = stringResource(R.string.voice_in_use_notice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(14.dp),
            )
        }

        viewModel.notice?.let { currentNotice ->
            NoticeCard(notice = currentNotice)
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.voice_styles_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((key, label) in viewModel.availableStyleTabs()) {
                    FilterChip(
                        selected = viewModel.selectedStyleKey == key,
                        onClick = { viewModel.selectStyle(key) },
                        label = { Text(label) },
                        modifier = Modifier.testTag(VoiceTags.styleTab(key)),
                    )
                }
                if (!viewModel.addingCustomStyle && viewModel.styles.size < VoicePresets.MAX_STYLES) {
                    OutlinedButton(
                        onClick = viewModel::openAddCustomStyle,
                        modifier = Modifier.testTag(VoiceTags.ADD_STYLE_BUTTON),
                    ) {
                        Text(stringResource(R.string.voice_new_style_button))
                    }
                }
            }

            if (viewModel.addingCustomStyle) {
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = viewModel.customStyleDraft,
                            onValueChange = viewModel::onCustomStyleDraftChanged,
                            label = { Text(stringResource(R.string.voice_new_style_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(VoiceTags.NEW_STYLE_INPUT),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = viewModel::confirmCustomStyle,
                                enabled = viewModel.customStyleDraft.isNotBlank(),
                                modifier = Modifier.testTag(VoiceTags.NEW_STYLE_SAVE),
                            ) {
                                Text(stringResource(R.string.voice_new_style_save))
                            }
                            TextButton(onClick = viewModel::cancelAddCustomStyle) {
                                Text(stringResource(R.string.voice_cancel))
                            }
                        }
                    }
                }
            }
        }

        val pending = viewModel.pendingImport
        if (pending != null) {
            WhichOneIsYouCard(
                pending = pending,
                busy = viewModel.busy,
                onSelect = viewModel::selectImportParticipant,
                onConfirm = viewModel::confirmImportParticipant,
                onCancel = viewModel::cancelImport,
            )
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.voice_add_writing_heading, viewModel.selectedStyleLabel),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.voice_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Button(
                    onClick = onAddRecording,
                    enabled = !viewModel.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(VoiceTags.ADD_RECORDING),
                ) {
                    Text(stringResource(R.string.voice_add_recording_button))
                }
                Text(
                    text = stringResource(R.string.voice_add_recording_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider()

                OutlinedButton(
                    onClick = onImportFileClick,
                    enabled = !viewModel.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(VoiceTags.IMPORT_FILE),
                ) {
                    Text(stringResource(R.string.voice_import_file_button))
                }
                Text(
                    text = stringResource(R.string.voice_import_file_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider()

                OutlinedTextField(
                    value = viewModel.pastedText,
                    onValueChange = viewModel::onPastedTextChanged,
                    label = { Text(stringResource(R.string.voice_paste_label)) },
                    placeholder = { Text(stringResource(R.string.voice_paste_placeholder)) },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(VoiceTags.PASTE_INPUT),
                )

                Button(
                    onClick = viewModel::learnFromPastedText,
                    enabled = !viewModel.busy && viewModel.pastedText.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(VoiceTags.LEARN_PASTED),
                ) {
                    Text(stringResource(R.string.voice_learn_pasted_button))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhichOneIsYouCard(
    pending: PendingChatImport,
    busy: Boolean,
    onSelect: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.voice_which_one_is_you_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.voice_which_one_is_you_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )

            for (choice in pending.participants) {
                val selected = pending.selectedParticipantId == choice.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = selected,
                            onClick = { onSelect(choice.id) },
                            role = Role.RadioButton,
                        )
                        .heightIn(min = 48.dp)
                        .padding(vertical = 6.dp)
                        .testTag(VoiceTags.importParticipant(choice.id)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Column {
                        Text(
                            text = choice.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = pluralStringResource(
                                R.plurals.voice_participant_message_count,
                                choice.textMessageCount,
                                choice.textMessageCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onConfirm,
                    enabled = !busy && pending.selectedParticipantId != null,
                    modifier = Modifier.testTag(VoiceTags.IMPORT_CONFIRM),
                ) {
                    Text(stringResource(R.string.voice_use_only_my_messages))
                }
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag(VoiceTags.IMPORT_CANCEL),
                ) {
                    Text(stringResource(R.string.voice_cancel))
                }
            }
        }
    }
}

@Composable
private fun ResultPane(viewModel: VoiceViewModel) {
    val activeStyle = viewModel.selectedStyle
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.voice_result_heading, viewModel.selectedStyleLabel),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )

                if (activeStyle == null || activeStyle.profile.messageCount == 0) {
                    Text(
                        text = stringResource(R.string.voice_empty_style_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val traits = VoiceSummary.traitsFor(activeStyle)
                    val summary = VoiceSummary.summaryLine(activeStyle)

                    Text(
                        text = pluralStringResource(
                            R.plurals.voice_learned_from_count,
                            activeStyle.profile.messageCount,
                            activeStyle.profile.messageCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (summary.isNotEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.testTag(VoiceTags.SUMMARY_TEXT),
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.voice_all_traits_removed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(VoiceTags.SUMMARY_TEXT),
                        )
                    }

                    if (traits.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.voice_traits_subheading),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        for (trait in traits) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(VoiceTags.traitRow(trait.key)),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = trait.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = { viewModel.removeTrait(activeStyle.key, trait.key) },
                                    modifier = Modifier.testTag(VoiceTags.removeTrait(trait.key)),
                                ) {
                                    Text(stringResource(R.string.voice_remove_trait))
                                }
                            }
                        }
                    }

                    if (activeStyle.suppressedTraits.isNotEmpty()) {
                        TextButton(
                            onClick = { viewModel.restoreTraits(activeStyle.key) },
                            modifier = Modifier.testTag(VoiceTags.RESTORE_TRAITS),
                        ) {
                            Text(stringResource(R.string.voice_restore_traits))
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.voice_stored_summary_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedButton(
                        onClick = { viewModel.requestDeleteStyle(activeStyle.key) },
                        modifier = Modifier.testTag(VoiceTags.DELETE_STYLE),
                    ) {
                        Text(stringResource(R.string.voice_delete_style_button, activeStyle.label))
                    }
                }
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.voice_controls_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val label = stringResource(R.string.voice_pause_label)
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(
                                if (viewModel.paused) {
                                    R.string.voice_pause_on_hint
                                } else {
                                    R.string.voice_pause_off_hint
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = viewModel.paused,
                        onCheckedChange = viewModel::togglePaused,
                        modifier = Modifier.testTag(VoiceTags.PAUSE_SWITCH).semantics { contentDescription = label },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val label = stringResource(R.string.voice_learn_label)
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = stringResource(R.string.voice_learn_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = viewModel.learnFromUse,
                        onCheckedChange = viewModel::toggleLearnFromUse,
                        modifier = Modifier.testTag(VoiceTags.LEARN_SWITCH).semantics { contentDescription = label },
                    )
                }

                if (viewModel.styles.isNotEmpty()) {
                    HorizontalDivider()
                    OutlinedButton(
                        onClick = viewModel::requestDeleteAll,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(VoiceTags.DELETE_ALL),
                    ) {
                        Text(stringResource(R.string.voice_delete_all_button))
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(notice: VoiceNotice) {
    val text = when (notice) {
        is VoiceNotice.Learned -> pluralStringResource(
            R.plurals.voice_notice_learned,
            notice.messageCount,
            notice.messageCount,
        )
        VoiceNotice.NothingToLearn -> stringResource(R.string.voice_notice_nothing_to_learn)
        VoiceNotice.FileTooLarge -> stringResource(R.string.voice_notice_file_too_large)
        VoiceNotice.FileUnsafeXml -> stringResource(R.string.voice_notice_file_unsafe_xml)
        VoiceNotice.FileUnsupported -> stringResource(R.string.voice_notice_file_unsupported)
        VoiceNotice.FileReadFailed -> stringResource(R.string.voice_notice_file_read_failed)
        VoiceNotice.NoFilePicker -> stringResource(R.string.voice_notice_no_file_picker)
        VoiceNotice.SaveFailed -> stringResource(R.string.voice_notice_save_failed)
        VoiceNotice.StyleNameInvalid -> stringResource(R.string.voice_notice_style_name_invalid)
        VoiceNotice.TooManyStyles -> stringResource(R.string.voice_notice_too_many_styles)
        VoiceNotice.StyleDeleted -> stringResource(R.string.voice_notice_style_deleted)
        VoiceNotice.AllDeleted -> stringResource(R.string.voice_notice_all_deleted)
        VoiceNotice.DeleteFailed -> stringResource(R.string.voice_notice_delete_failed)
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(VoiceTags.NOTICE)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp),
        )
    }
}
