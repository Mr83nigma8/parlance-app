package app.parlance.feature.makeover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.biocheck.BioReport
import app.parlance.core.biocheck.Severity
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.makeover.Priority
import app.parlance.core.makeover.Readiness
import app.parlance.core.makeover.Section

/** Test tags for X Makeover UI tests. */
internal object MakeoverTags {
    const val BACK = "makeover_back"
    const val NOTICE = "makeover_notice"
    const val EMPTY_STATE = "makeover_empty_state"
    const val UNREADABLE_BANNER = "makeover_unreadable_banner"
    const val UNREADABLE_RESET = "makeover_unreadable_reset"

    const val LIMITS_NOTE = "makeover_limits_note"
    const val CUSTOM_APP_INPUT = "makeover_custom_app_input"
    const val BIO_LIMIT_INPUT = "makeover_bio_limit_input"
    const val PROMPT_LIMIT_INPUT = "makeover_prompt_limit_input"
    const val BIO_INPUT = "makeover_bio_input"
    const val BIO_COUNT = "makeover_bio_count"
    const val BIO_HIGHLIGHT = "makeover_bio_highlight"
    const val BIO_TIPS = "makeover_bio_tips"
    const val ADD_PROMPT = "makeover_add_prompt"

    const val ADD_PHOTO = "makeover_add_photo"
    const val REPORT_CARD = "makeover_report_card"
    const val SCORE_PHOTOS = "makeover_score_photos"
    const val SCORE_WRITING = "makeover_score_writing"
    const val SCORE_OVERALL = "makeover_score_overall"
    const val PRIORITIES_LIST = "makeover_priorities_list"
    const val DISCLAIMER = "makeover_disclaimer"

    const val SNAPSHOT_LABEL_INPUT = "makeover_snapshot_label_input"
    const val SAVE_REPORT = "makeover_save_report"
    const val DIFF_CARD = "makeover_diff_card"
    const val DELETE_ALL = "makeover_delete_all"
    const val CONFIRM_DELETE = "makeover_confirm_delete"
    const val CANCEL_DELETE = "makeover_cancel_delete"

    fun appChip(preset: MakeoverAppPreset): String = "makeover_app_${preset.name}"
    fun promptQuestion(index: Int): String = "makeover_prompt_q_$index"
    fun promptAnswer(index: Int): String = "makeover_prompt_a_$index"
    fun promptRemove(index: Int): String = "makeover_prompt_remove_$index"
    fun photoSoloToggle(index: Int): String = "makeover_photo_solo_$index"
    fun photoCategoryChip(index: Int, category: StoredPhotoCategory): String =
        "makeover_photo_${index}_cat_${category.name}"

    fun photoClarityChip(index: Int, clarity: PhotoClarityLevel): String =
        "makeover_photo_${index}_clarity_${clarity.name}"

    fun photoDuplicateToggle(index: Int): String = "makeover_photo_dup_$index"
    fun photoRemove(index: Int): String = "makeover_photo_remove_$index"
    fun snapshotChip(id: String): String = "makeover_snapshot_chip_$id"
    fun snapshotDelete(id: String): String = "makeover_snapshot_delete_$id"
}

/**
 * X Makeover screen (issue #158): checks profile bio, prompts, and an optional photo lineup
 * summary on the phone using `:core:biocheck` and `:core:makeover`.
 *
 * One column on the Galaxy Z Fold8's cover screen; two side-by-side panes from 600 dp.
 */
@Composable
fun MakeoverScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MakeoverContent(
        onBack = onBack,
        viewModel = hiltViewModel(),
        modifier = modifier,
    )
}

@Composable
internal fun MakeoverContent(
    onBack: () -> Unit,
    viewModel: MakeoverViewModel,
    modifier: Modifier = Modifier,
) {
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
            MakeoverTopBar(onBack = onBack)
            if (viewModel.busy || !viewModel.loaded) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (viewModel.storageUnreadable) {
                UnreadableMakeoverBanner(
                    onDeleteAll = viewModel::requestDeleteAll,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                AdaptivePanes(
                    first = { EditorPane(viewModel = viewModel) },
                    second = { ReportAndHistoryPane(viewModel = viewModel) },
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

    val pending = viewModel.pendingDelete
    if (pending != null) {
        DeleteMakeoverDialog(pending = pending, viewModel = viewModel)
    }
}

@Composable
private fun MakeoverTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag(MakeoverTags.BACK),
        ) {
            Icon(
                painter = painterResource(R.drawable.makeover_ic_back),
                contentDescription = stringResource(R.string.makeover_back),
            )
        }
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = stringResource(R.string.makeover_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.makeover_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnreadableMakeoverBanner(
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag(MakeoverTags.UNREADABLE_BANNER),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.makeover_unreadable_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = stringResource(R.string.makeover_unreadable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Button(
                onClick = onDeleteAll,
                modifier = Modifier.testTag(MakeoverTags.UNREADABLE_RESET),
            ) {
                Text(stringResource(R.string.makeover_unreadable_reset))
            }
        }
    }
}

@Composable
private fun EditorPane(viewModel: MakeoverViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        viewModel.notice?.let { notice ->
            MakeoverNoticeCard(notice = notice, onDismiss = viewModel::dismissNotice)
        }

        if (!viewModel.evaluation.hasAnyInput && viewModel.snapshots.isEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(MakeoverTags.EMPTY_STATE),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.makeover_empty_heading),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(R.string.makeover_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        WritingEditorCard(viewModel = viewModel)
        PhotoLineupSummaryCard(viewModel = viewModel)
    }
}

@Composable
private fun MakeoverNoticeCard(
    notice: MakeoverNotice,
    onDismiss: () -> Unit,
) {
    val msgRes = when (notice) {
        MakeoverNotice.REPORT_SAVED -> R.string.makeover_notice_saved
        MakeoverNotice.REPORT_DELETED -> R.string.makeover_notice_deleted
        MakeoverNotice.DELETED_ALL -> R.string.makeover_notice_deleted_all
        MakeoverNotice.SAVE_FAILED -> R.string.makeover_notice_save_failed
        MakeoverNotice.DELETE_FAILED -> R.string.makeover_notice_delete_failed
    }
    val isError = notice == MakeoverNotice.SAVE_FAILED || notice == MakeoverNotice.DELETE_FAILED
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(MakeoverTags.NOTICE)
            .semantics { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(
            containerColor = if (isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(msgRes),
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.makeover_notice_dismiss))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WritingEditorCard(viewModel: MakeoverViewModel) {
    val draft = viewModel.draft
    val bioCount = MakeoverEngineBridge.codePointLength(draft.bioText)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.makeover_writing_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )

            Text(
                text = stringResource(R.string.makeover_app_label),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MakeoverAppPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = draft.appPreset == preset,
                        onClick = { viewModel.selectAppPreset(preset) },
                        label = { Text(preset.defaultName) },
                        modifier = Modifier.testTag(MakeoverTags.appChip(preset)),
                    )
                }
            }

            if (draft.appPreset == MakeoverAppPreset.OTHER) {
                OutlinedTextField(
                    value = draft.customAppName,
                    onValueChange = viewModel::onCustomAppNameChange,
                    label = { Text(stringResource(R.string.makeover_custom_app_label)) },
                    placeholder = { Text(stringResource(R.string.makeover_custom_app_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(MakeoverTags.CUSTOM_APP_INPUT),
                )
            }

            Text(
                text = stringResource(R.string.makeover_limits_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(MakeoverTags.LIMITS_NOTE),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = viewModel.bioLimitText,
                    onValueChange = viewModel::onBioLimitChange,
                    label = { Text(stringResource(R.string.makeover_bio_limit_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(MakeoverTags.BIO_LIMIT_INPUT),
                )
                OutlinedTextField(
                    value = viewModel.promptLimitText,
                    onValueChange = viewModel::onPromptLimitChange,
                    label = { Text(stringResource(R.string.makeover_prompt_limit_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(MakeoverTags.PROMPT_LIMIT_INPUT),
                )
            }

            OutlinedTextField(
                value = draft.bioText,
                onValueChange = viewModel::onBioTextChange,
                label = { Text(stringResource(R.string.makeover_bio_label)) },
                placeholder = { Text(stringResource(R.string.makeover_bio_hint)) },
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(MakeoverTags.BIO_INPUT),
            )
            Text(
                text = stringResource(R.string.makeover_char_count, bioCount, draft.bioLimit),
                style = MaterialTheme.typography.bodySmall,
                color = if (bioCount > draft.bioLimit) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.testTag(MakeoverTags.BIO_COUNT),
            )

            viewModel.evaluation.bioReport?.let { report ->
                LiveBioTipsBlock(
                    text = draft.bioText,
                    report = report,
                    highlightTag = MakeoverTags.BIO_HIGHLIGHT,
                    tipsTag = MakeoverTags.BIO_TIPS,
                )
            }

            SuggestWordingSection(
                target = WordingTarget.Bio,
                tagKey = "bio",
                buttonTag = MakeoverWordingTags.BIO_SUGGEST_BUTTON,
                enabled = draft.bioText.isNotBlank(),
                pendingPreview = viewModel.pendingPreview,
                state = viewModel.wordingStates[WordingTarget.Bio],
                onRequest = { viewModel.requestBetterWording(WordingTarget.Bio) },
                onConfirmSend = viewModel::confirmWordingPreview,
                onCancelPreview = viewModel::cancelWordingPreview,
                onUseOption = { text -> viewModel.applySuggestedWording(WordingTarget.Bio, text) },
                onDismissResult = { viewModel.dismissWordingResult(WordingTarget.Bio) },
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.makeover_prompts_heading),
                    style = MaterialTheme.typography.titleSmall,
                )
                OutlinedButton(
                    onClick = viewModel::addPrompt,
                    enabled = draft.prompts.size < MakeoverViewModel.MAX_PROMPTS,
                    modifier = Modifier.testTag(MakeoverTags.ADD_PROMPT),
                ) {
                    Text(stringResource(R.string.makeover_add_prompt))
                }
            }

            draft.prompts.forEachIndexed { index, prompt ->
                val answerCount = MakeoverEngineBridge.codePointLength(prompt.answer)
                val promptTarget = WordingTarget.Prompt(prompt.id)
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = prompt.question,
                            onValueChange = { viewModel.onPromptQuestionChange(prompt.id, it) },
                            label = { Text(stringResource(R.string.makeover_prompt_question_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(MakeoverTags.promptQuestion(index)),
                        )
                        OutlinedTextField(
                            value = prompt.answer,
                            onValueChange = { viewModel.onPromptAnswerChange(prompt.id, it) },
                            label = { Text(stringResource(R.string.makeover_prompt_answer_label)) },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(MakeoverTags.promptAnswer(index)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.makeover_char_count, answerCount, draft.promptLimit),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (answerCount > draft.promptLimit) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            TextButton(
                                onClick = { viewModel.removePrompt(prompt.id) },
                                modifier = Modifier.testTag(MakeoverTags.promptRemove(index)),
                            ) {
                                Text(stringResource(R.string.makeover_remove_prompt))
                            }
                        }
                        viewModel.evaluation.promptReports[prompt.id]?.let { report ->
                            LiveBioTipsBlock(text = prompt.answer, report = report)
                        }
                        SuggestWordingSection(
                            target = promptTarget,
                            tagKey = "prompt_$index",
                            buttonTag = MakeoverWordingTags.promptSuggestButton(index),
                            enabled = prompt.answer.isNotBlank(),
                            pendingPreview = viewModel.pendingPreview,
                            state = viewModel.wordingStates[promptTarget],
                            onRequest = { viewModel.requestBetterWording(promptTarget) },
                            onConfirmSend = viewModel::confirmWordingPreview,
                            onCancelPreview = viewModel::cancelWordingPreview,
                            onUseOption = { text -> viewModel.applySuggestedWording(promptTarget, text) },
                            onDismissResult = { viewModel.dismissWordingResult(promptTarget) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveBioTipsBlock(
    text: String,
    report: BioReport,
    highlightTag: String? = null,
    tipsTag: String? = null,
) {
    val cautionBg = MaterialTheme.colorScheme.errorContainer
    val cautionFg = MaterialTheme.colorScheme.onErrorContainer
    val infoBg = MaterialTheme.colorScheme.tertiaryContainer
    val infoFg = MaterialTheme.colorScheme.onTertiaryContainer

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.makeover_live_tips_heading),
            style = MaterialTheme.typography.labelLarge,
        )
        if (report.tips.isEmpty()) {
            Text(
                text = stringResource(R.string.makeover_live_tips_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        val highlighted = buildAnnotatedString {
            append(text)
            for (tip in report.tips) {
                val style = if (tip.severity == Severity.CAUTION) {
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
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (highlightTag != null) Modifier.testTag(highlightTag) else Modifier),
        ) {
            Text(
                text = highlighted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(10.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .then(if (tipsTag != null) Modifier.testTag(tipsTag) else Modifier),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            report.tips.forEach { tip ->
                val tagLabel = stringResource(
                    if (tip.severity == Severity.CAUTION) {
                        R.string.makeover_severity_caution
                    } else {
                        R.string.makeover_severity_info
                    },
                )
                Text(
                    text = "$tagLabel: ${tip.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (tip.severity == Severity.CAUTION) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoLineupSummaryCard(viewModel: MakeoverViewModel) {
    val connected = viewModel.connectedLineup
    if (connected != null) {
        ConnectedPhotosSummaryCard(
            lineup = connected,
            onRefresh = viewModel::refreshConnectedPhotos,
        )
        return
    }
    val slots = viewModel.draft.photoSlots
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.makeover_photos_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                OutlinedButton(
                    onClick = viewModel::addPhotoSlot,
                    enabled = slots.size < MakeoverViewModel.MAX_PHOTOS,
                    modifier = Modifier.testTag(MakeoverTags.ADD_PHOTO),
                ) {
                    Text(stringResource(R.string.makeover_add_photo))
                }
            }
            Text(
                text = stringResource(R.string.makeover_photos_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            slots.forEachIndexed { index, slot ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.makeover_photo_slot_title, index + 1),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            TextButton(
                                onClick = { viewModel.removePhotoSlot(slot.id) },
                                modifier = Modifier.testTag(MakeoverTags.photoRemove(index)),
                            ) {
                                Text(stringResource(R.string.makeover_remove_prompt))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.makeover_photo_solo_face),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = slot.clearSoloFace,
                                onCheckedChange = { viewModel.togglePhotoSoloFace(slot.id) },
                                modifier = Modifier.testTag(MakeoverTags.photoSoloToggle(index)),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.makeover_photo_duplicate),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = slot.duplicateOfAnother,
                                onCheckedChange = { viewModel.togglePhotoDuplicate(slot.id) },
                                modifier = Modifier.testTag(MakeoverTags.photoDuplicateToggle(index)),
                            )
                        }

                        Text(
                            text = stringResource(R.string.makeover_photo_clarity_label),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PhotoClarityLevel.entries.forEach { clarity ->
                                FilterChip(
                                    selected = slot.clarity == clarity,
                                    onClick = { viewModel.selectPhotoClarity(slot.id, clarity) },
                                    label = { Text(clarityLabel(clarity)) },
                                    modifier = Modifier.testTag(MakeoverTags.photoClarityChip(index, clarity)),
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.makeover_photo_categories_label),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StoredPhotoCategory.entries.forEach { category ->
                                FilterChip(
                                    selected = category in slot.categories,
                                    onClick = { viewModel.togglePhotoCategory(slot.id, category) },
                                    label = { Text(photoCategoryLabel(category)) },
                                    modifier = Modifier.testTag(MakeoverTags.photoCategoryChip(index, category)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportAndHistoryPane(viewModel: MakeoverViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ReadinessReportCard(viewModel = viewModel)
        SavedSnapshotsCard(viewModel = viewModel)
        PrivacyResetCard(
            hasSavedData = viewModel.snapshots.isNotEmpty() || viewModel.evaluation.hasAnyInput,
            onDeleteAll = viewModel::requestDeleteAll,
        )
    }
}

@Composable
private fun ReadinessReportCard(viewModel: MakeoverViewModel) {
    val report = viewModel.evaluation.report
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(MakeoverTags.REPORT_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.makeover_report_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScoreTile(
                    label = stringResource(R.string.makeover_score_photos),
                    readiness = report.photos,
                    tag = MakeoverTags.SCORE_PHOTOS,
                    modifier = Modifier.weight(1f),
                )
                ScoreTile(
                    label = stringResource(R.string.makeover_score_writing),
                    readiness = report.writing,
                    tag = MakeoverTags.SCORE_WRITING,
                    modifier = Modifier.weight(1f),
                )
                ScoreTile(
                    label = stringResource(R.string.makeover_score_overall),
                    readiness = report.overall,
                    tag = MakeoverTags.SCORE_OVERALL,
                    modifier = Modifier.weight(1f),
                )
            }

            if (report.photos.score == null) {
                Text(
                    text = stringResource(R.string.makeover_photos_missing_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = stringResource(R.string.makeover_priorities_heading),
                style = MaterialTheme.typography.titleSmall,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .testTag(MakeoverTags.PRIORITIES_LIST),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (report.priorities.isEmpty()) {
                    Text(
                        text = stringResource(R.string.makeover_priorities_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    report.priorities.forEachIndexed { index, priority ->
                        val sectionText = stringResource(
                            if (priority.action.section == Section.PHOTOS) {
                                R.string.makeover_section_photos
                            } else {
                                R.string.makeover_section_writing
                            },
                        )
                        Text(
                            text = stringResource(
                                R.string.makeover_priority_item,
                                index + 1,
                                "$sectionText — ${priorityText(priority)}",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            HorizontalDivider()
            Text(
                text = stringResource(R.string.makeover_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(MakeoverTags.DISCLAIMER),
            )
        }
    }
}

@Composable
private fun ScoreTile(
    label: String,
    readiness: Readiness,
    tag: String,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .testTag(tag),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (readiness.score != null) {
                    stringResource(R.string.makeover_score_value, readiness.score!!)
                } else {
                    stringResource(R.string.makeover_not_enough_data)
                },
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedSnapshotsCard(viewModel: MakeoverViewModel) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.makeover_snapshots_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            OutlinedTextField(
                value = viewModel.snapshotLabelInput,
                onValueChange = viewModel::onSnapshotLabelChange,
                placeholder = { Text(stringResource(R.string.makeover_snapshot_label_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(MakeoverTags.SNAPSHOT_LABEL_INPUT),
            )
            Button(
                onClick = viewModel::saveSnapshot,
                enabled = viewModel.evaluation.hasAnyInput && !viewModel.busy,
                modifier = Modifier.testTag(MakeoverTags.SAVE_REPORT),
            ) {
                Text(stringResource(R.string.makeover_save_report))
            }

            if (viewModel.snapshots.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.makeover_compare_pick),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    viewModel.snapshots.forEach { snapshot ->
                        FilterChip(
                            selected = snapshot.id == viewModel.selectedCompareSnapshotId,
                            onClick = { viewModel.selectCompareSnapshot(snapshot.id) },
                            label = { Text(snapshot.label) },
                            modifier = Modifier.testTag(MakeoverTags.snapshotChip(snapshot.id)),
                        )
                    }
                }

                viewModel.snapshots.forEach { snapshot ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${snapshot.label} (${snapshot.savedDate})",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { viewModel.requestDeleteSnapshot(snapshot.id) },
                            modifier = Modifier.testTag(MakeoverTags.snapshotDelete(snapshot.id)),
                        ) {
                            Text(stringResource(R.string.makeover_delete))
                        }
                    }
                }
            }

            val earlier = viewModel.selectedCompareSnapshot
            val diff = viewModel.comparisonDiff
            if (earlier != null && diff != null) {
                OutlinedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {}
                        .testTag(MakeoverTags.DIFF_CARD),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.makeover_diff_heading, earlier.label),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val deltaParts = buildList {
                            diff.photoDelta?.let { add("${stringResource(R.string.makeover_score_photos)} ${signedDelta(it)}") }
                            diff.writingDelta?.let { add("${stringResource(R.string.makeover_score_writing)} ${signedDelta(it)}") }
                            diff.overallDelta?.let { add("${stringResource(R.string.makeover_score_overall)} ${signedDelta(it)}") }
                        }
                        if (deltaParts.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.makeover_diff_deltas, deltaParts.joinToString(" · ")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DiffSection(
                            heading = stringResource(R.string.makeover_diff_fixed, diff.resolved.size),
                            items = diff.resolved,
                        )
                        DiffSection(
                            heading = stringResource(R.string.makeover_diff_open, diff.remaining.size),
                            items = diff.remaining,
                        )
                        DiffSection(
                            heading = stringResource(R.string.makeover_diff_new, diff.introduced.size),
                            items = diff.introduced,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffSection(
    heading: String,
    items: List<Priority>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = heading, style = MaterialTheme.typography.labelMedium)
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.makeover_diff_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            items.forEach { item ->
                Text(
                    text = "• ${priorityText(item)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun PrivacyResetCard(
    hasSavedData: Boolean,
    onDeleteAll: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.makeover_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasSavedData) {
                OutlinedButton(
                    onClick = onDeleteAll,
                    modifier = Modifier.testTag(MakeoverTags.DELETE_ALL),
                ) {
                    Text(stringResource(R.string.makeover_delete_all))
                }
            }
        }
    }
}

@Composable
private fun DeleteMakeoverDialog(
    pending: PendingMakeoverDelete,
    viewModel: MakeoverViewModel,
) {
    val (title, body) = when (pending) {
        is PendingMakeoverDelete.Snapshot -> {
            val label = viewModel.snapshots.firstOrNull { it.id == pending.snapshotId }?.label.orEmpty()
            stringResource(R.string.makeover_confirm_delete_one_title) to
                stringResource(R.string.makeover_confirm_delete_one_body, label)
        }

        PendingMakeoverDelete.All -> {
            stringResource(R.string.makeover_confirm_delete_all_title) to
                stringResource(R.string.makeover_confirm_delete_all_body)
        }
    }
    AlertDialog(
        onDismissRequest = viewModel::dismissPendingDelete,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            Button(
                onClick = viewModel::confirmPendingDelete,
                modifier = Modifier.testTag(MakeoverTags.CONFIRM_DELETE),
            ) {
                Text(stringResource(R.string.makeover_confirm_delete_button))
            }
        },
        dismissButton = {
            TextButton(
                onClick = viewModel::dismissPendingDelete,
                modifier = Modifier.testTag(MakeoverTags.CANCEL_DELETE),
            ) {
                Text(stringResource(R.string.makeover_cancel))
            }
        },
    )
}

@Composable
private fun priorityText(priority: Priority): String {
    val slot = priority.slotIndex
    return if (slot != null) {
        stringResource(R.string.makeover_priority_photo_prefix, slot + 1, priority.tip)
    } else {
        priority.tip
    }
}

@Composable
private fun clarityLabel(clarity: PhotoClarityLevel): String = when (clarity) {
    PhotoClarityLevel.CLEAR -> stringResource(R.string.makeover_clarity_clear)
    PhotoClarityLevel.OKAY -> stringResource(R.string.makeover_clarity_okay)
    PhotoClarityLevel.BLURRY_OR_DIM -> stringResource(R.string.makeover_clarity_blurry)
}

@Composable
private fun photoCategoryLabel(category: StoredPhotoCategory): String = when (category) {
    StoredPhotoCategory.PRIMARY -> stringResource(R.string.makeover_cat_primary)
    StoredPhotoCategory.EVERYDAY -> stringResource(R.string.makeover_cat_everyday)
    StoredPhotoCategory.FULL_BODY -> stringResource(R.string.makeover_cat_full_body)
    StoredPhotoCategory.HOBBIES -> stringResource(R.string.makeover_cat_hobbies)
    StoredPhotoCategory.TRAVEL -> stringResource(R.string.makeover_cat_travel)
    StoredPhotoCategory.SPORTS_FITNESS -> stringResource(R.string.makeover_cat_sports)
    StoredPhotoCategory.PETS -> stringResource(R.string.makeover_cat_pets)
    StoredPhotoCategory.OUTDOORS -> stringResource(R.string.makeover_cat_outdoors)
    StoredPhotoCategory.PROFESSIONAL_FORMAL -> stringResource(R.string.makeover_cat_formal)
    StoredPhotoCategory.SOCIAL -> stringResource(R.string.makeover_cat_social)
    StoredPhotoCategory.VIBE -> stringResource(R.string.makeover_cat_vibe)
    StoredPhotoCategory.CUSTOM -> stringResource(R.string.makeover_cat_custom)
}

private fun signedDelta(value: Int): String = if (value > 0) "+$value" else value.toString()
