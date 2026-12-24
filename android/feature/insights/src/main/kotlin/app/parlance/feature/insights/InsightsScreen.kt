package app.parlance.feature.insights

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.parlance.core.designsystem.inputs.DateField
import app.parlance.core.designsystem.inputs.dateLabel
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.insights.Advice
import app.parlance.core.insights.Metric
import app.parlance.core.insights.Provenance
import app.parlance.core.insights.Reason
import app.parlance.core.insights.Verdict
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Test tags for X Insights UI tests. */
internal object InsightsTags {
    const val BACK = "insights_back"
    const val NOTICE = "insights_notice"
    const val EMPTY_STATE = "insights_empty_state"
    const val EMPTY_ADD_BUTTON = "insights_empty_add_button"
    const val UNREADABLE_BANNER = "insights_unreadable_banner"
    const val UNREADABLE_RESET = "insights_unreadable_reset"

    const val ADD_VERSION_BUTTON = "insights_add_version_button"
    const val VERSION_FORM = "insights_version_form"
    const val VERSION_NAME_INPUT = "insights_version_name_input"
    const val VERSION_APP_INPUT = "insights_version_app_input"
    const val VERSION_ADD_PERIOD = "insights_version_add_period"
    const val VERSION_SAVE = "insights_version_save"
    const val VERSION_CANCEL = "insights_version_cancel"
    const val VERSION_ERROR = "insights_version_error"

    const val RESULT_FORM = "insights_result_form"
    const val RESULT_FROM_INPUT = "insights_result_from_input"
    const val RESULT_UNTIL_INPUT = "insights_result_until_input"
    const val RESULT_SAVE = "insights_result_save"
    const val RESULT_CANCEL = "insights_result_cancel"
    const val RESULT_ERROR = "insights_result_error"

    const val REPORT_CARD = "insights_report_card"
    const val REPLY_RATE_TEXT = "insights_reply_rate_text"
    const val COMPARE_CARD = "insights_compare_card"
    const val COMPARE_VERDICT = "insights_compare_verdict"
    const val COMPARE_REASON = "insights_compare_reason"
    const val COMPARE_ADVICE = "insights_compare_advice"
    const val COMPARE_CAVEAT = "insights_compare_caveat"
    const val COMPARE_SOURCES = "insights_compare_sources"

    const val DELETE_ALL = "insights_delete_all"
    const val CONFIRM_DELETE_BUTTON = "insights_confirm_delete_button"
    const val CANCEL_DELETE_BUTTON = "insights_cancel_delete_button"

    fun kindChip(kind: StoredAssetKind): String = "insights_kind_${kind.name}"
    fun platformChip(platform: String): String = "insights_platform_$platform"
    fun periodStartInput(index: Int): String = "insights_period_start_$index"
    fun periodEndInput(index: Int): String = "insights_period_end_$index"
    fun periodSourceChip(index: Int, source: StoredProvenance): String =
        "insights_period_source_${index}_${source.name}"

    fun periodRemoveButton(index: Int): String = "insights_period_remove_$index"
    fun resultSourceChip(source: StoredProvenance): String = "insights_result_source_${source.name}"
    fun resultMetricInput(metric: StoredMetric): String = "insights_result_metric_${metric.name}"

    fun versionCard(id: String): String = "insights_version_$id"
    fun versionEditButton(id: String): String = "insights_version_edit_$id"
    fun versionAddResultsButton(id: String): String = "insights_version_add_results_$id"
    fun versionDeleteButton(id: String): String = "insights_version_delete_$id"

    fun metricRow(metric: Metric): String = "insights_metric_row_${metric.name}"
    fun resultEntryRow(id: String): String = "insights_entry_$id"
    fun resultEntryEdit(id: String): String = "insights_entry_edit_$id"
    fun resultEntryDelete(id: String): String = "insights_entry_delete_$id"

    fun compareBaselineChip(id: String): String = "insights_compare_baseline_$id"
    fun compareCandidateChip(id: String): String = "insights_compare_candidate_$id"
    fun compareTargetChip(target: ComparisonTarget): String = "insights_compare_target_${target.name}"
}

/**
 * X Insights screen (issue #152): records profile versions, live periods, and typed results on
 * the phone, shows rates and ranges with `:core:insights`, and compares two versions honestly.
 *
 * One column on the Galaxy Z Fold8's cover screen; two side-by-side panes from 600 dp.
 */
@Composable
fun InsightsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    InsightsContent(
        onBack = onBack,
        viewModel = hiltViewModel(),
        modifier = modifier,
    )
}

@Composable
internal fun InsightsContent(
    onBack: () -> Unit,
    viewModel: InsightsViewModel,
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
            InsightsTopBar(onBack = onBack)
            if (viewModel.busy || !viewModel.loaded) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (viewModel.storageUnreadable) {
                UnreadableInsightsBanner(
                    onDeleteAll = viewModel::requestDeleteAll,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                AdaptivePanes(
                    first = {
                        VersionsAndFormsPane(viewModel = viewModel)
                    },
                    second = {
                        ReportAndComparePane(viewModel = viewModel)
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

    val pendingDelete = viewModel.pendingDelete
    if (pendingDelete != null) {
        DeleteConfirmationDialog(
            pending = pendingDelete,
            viewModel = viewModel,
        )
    }
}

@Composable
private fun InsightsTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag(InsightsTags.BACK),
        ) {
            Icon(
                painter = painterResource(R.drawable.insights_ic_back),
                contentDescription = stringResource(R.string.insights_back),
            )
        }
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = stringResource(R.string.insights_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.insights_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnreadableInsightsBanner(
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag(InsightsTags.UNREADABLE_BANNER),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.insights_unreadable_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = stringResource(R.string.insights_unreadable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Button(
                onClick = onDeleteAll,
                modifier = Modifier.testTag(InsightsTags.UNREADABLE_RESET),
            ) {
                Text(stringResource(R.string.insights_unreadable_reset))
            }
        }
    }
}

@Composable
private fun VersionsAndFormsPane(viewModel: InsightsViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        viewModel.notice?.let { notice ->
            NoticeCard(notice = notice, onDismiss = viewModel::dismissNotice)
        }

        val versionDraft = viewModel.versionDraft
        val resultDraft = viewModel.resultDraft

        if (versionDraft != null) {
            VersionEditorCard(
                draft = versionDraft,
                viewModel = viewModel,
            )
        } else if (resultDraft != null) {
            ResultEditorCard(
                draft = resultDraft,
                viewModel = viewModel,
            )
        }

        if (viewModel.versions.isEmpty() && versionDraft == null) {
            EmptyStateCard(onAddFirst = viewModel::startAddVersion)
        } else if (viewModel.versions.isNotEmpty()) {
            VersionsListCard(viewModel = viewModel)
        }
    }
}

@Composable
private fun NoticeCard(
    notice: InsightsNotice,
    onDismiss: () -> Unit,
) {
    val messageRes = when (notice) {
        InsightsNotice.VERSION_SAVED -> R.string.insights_notice_version_saved
        InsightsNotice.VERSION_DELETED -> R.string.insights_notice_version_deleted
        InsightsNotice.PERIOD_DELETED -> R.string.insights_notice_period_deleted
        InsightsNotice.RESULT_SAVED -> R.string.insights_notice_result_saved
        InsightsNotice.RESULT_DELETED -> R.string.insights_notice_result_deleted
        InsightsNotice.DELETED_ALL -> R.string.insights_notice_deleted_all
        InsightsNotice.SAVE_FAILED -> R.string.insights_notice_save_failed
        InsightsNotice.DELETE_FAILED -> R.string.insights_notice_delete_failed
    }
    val isError = notice == InsightsNotice.SAVE_FAILED || notice == InsightsNotice.DELETE_FAILED
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(InsightsTags.NOTICE)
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
                text = stringResource(messageRes),
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.insights_notice_dismiss))
            }
        }
    }
}

@Composable
private fun EmptyStateCard(onAddFirst: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(InsightsTags.EMPTY_STATE),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.insights_empty_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.insights_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onAddFirst,
                modifier = Modifier.testTag(InsightsTags.EMPTY_ADD_BUTTON),
            ) {
                Text(stringResource(R.string.insights_add_first_version))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersionEditorCard(
    draft: VersionDraft,
    viewModel: InsightsViewModel,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(InsightsTags.VERSION_FORM),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(
                    if (draft.editingVersionId == null) {
                        R.string.insights_version_form_new
                    } else {
                        R.string.insights_version_form_edit
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )

            Text(
                text = stringResource(R.string.insights_version_kind_label),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StoredAssetKind.entries.forEach { kind ->
                    FilterChip(
                        selected = draft.kind == kind,
                        onClick = { viewModel.onVersionKindChange(kind) },
                        label = { Text(kindLabel(kind)) },
                        modifier = Modifier.testTag(InsightsTags.kindChip(kind)),
                    )
                }
            }

            OutlinedTextField(
                value = draft.label,
                onValueChange = viewModel::onVersionLabelChange,
                label = { Text(stringResource(R.string.insights_version_name_label)) },
                placeholder = { Text(stringResource(R.string.insights_version_name_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(InsightsTags.VERSION_NAME_INPUT),
            )

            Text(
                text = stringResource(R.string.insights_version_app_label),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                InsightsPlatforms.presets.forEach { preset ->
                    FilterChip(
                        selected = InsightsPlatforms.normalize(draft.platform).equals(preset, ignoreCase = true),
                        onClick = { viewModel.onVersionPlatformChange(preset) },
                        label = { Text(preset) },
                        modifier = Modifier.testTag(InsightsTags.platformChip(preset)),
                    )
                }
            }
            OutlinedTextField(
                value = draft.platform,
                onValueChange = viewModel::onVersionPlatformChange,
                label = { Text(stringResource(R.string.insights_version_app_label)) },
                placeholder = { Text(stringResource(R.string.insights_version_app_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(InsightsTags.VERSION_APP_INPUT),
            )

            Text(
                text = stringResource(R.string.insights_version_periods_label),
                style = MaterialTheme.typography.labelLarge,
            )

            draft.periods.forEachIndexed { index, period ->
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DateField(
                            value = InsightsDates.parse(period.startDate),
                            onChoose = { viewModel.onPeriodStartChange(period.id, InsightsDates.format(it)) },
                            label = stringResource(R.string.insights_period_start_label),
                            modifier = Modifier.fillMaxWidth().testTag(InsightsTags.periodStartInput(index)),
                        )
                        DateField(
                            value = InsightsDates.parse(period.endDate),
                            onChoose = { viewModel.onPeriodEndChange(period.id, InsightsDates.format(it)) },
                            label = stringResource(R.string.insights_period_end_label),
                            modifier = Modifier.fillMaxWidth().testTag(InsightsTags.periodEndInput(index)),
                            onClear = { viewModel.onPeriodEndChange(period.id, "") },
                        )
                        Text(
                            text = stringResource(R.string.insights_period_source_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StoredProvenance.entries.forEach { source ->
                                FilterChip(
                                    selected = period.source == source,
                                    onClick = { viewModel.onPeriodSourceChange(period.id, source) },
                                    label = { Text(provenanceLabel(source.toCore())) },
                                    modifier = Modifier.testTag(InsightsTags.periodSourceChip(index, source)),
                                )
                            }
                        }
                        if (draft.periods.size > 1) {
                            TextButton(
                                onClick = { viewModel.requestRemovePeriod(period.id) },
                                modifier = Modifier.testTag(InsightsTags.periodRemoveButton(index)),
                            ) {
                                Text(stringResource(R.string.insights_remove_period))
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = viewModel::addDraftPeriod,
                modifier = Modifier.testTag(InsightsTags.VERSION_ADD_PERIOD),
            ) {
                Text(stringResource(R.string.insights_add_period))
            }

            draft.error?.let { error ->
                Text(
                    text = versionErrorText(error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(InsightsTags.VERSION_ERROR),
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = viewModel::saveVersionDraft,
                    enabled = !viewModel.busy,
                    modifier = Modifier.testTag(InsightsTags.VERSION_SAVE),
                ) {
                    Text(stringResource(R.string.insights_save))
                }
                OutlinedButton(
                    onClick = viewModel::cancelVersionDraft,
                    modifier = Modifier.testTag(InsightsTags.VERSION_CANCEL),
                ) {
                    Text(stringResource(R.string.insights_cancel))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultEditorCard(
    draft: ResultDraft,
    viewModel: InsightsViewModel,
) {
    val version = viewModel.versions.firstOrNull { it.id == draft.versionId }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(InsightsTags.RESULT_FORM),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(
                    if (draft.editingResultId == null) {
                        R.string.insights_result_form_new
                    } else {
                        R.string.insights_result_form_edit
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (version != null) {
                Text(
                    text = "${version.label} · ${version.platform}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(R.string.insights_result_period_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(
                    value = InsightsDates.parse(draft.fromDate),
                    onChoose = { viewModel.onResultFromDateChange(InsightsDates.format(it)) },
                    label = stringResource(R.string.insights_result_from_label),
                    modifier = Modifier.fillMaxWidth().testTag(InsightsTags.RESULT_FROM_INPUT),
                )
                DateField(
                    value = InsightsDates.parse(draft.untilDate),
                    onChoose = { viewModel.onResultUntilDateChange(InsightsDates.format(it)) },
                    label = stringResource(R.string.insights_result_until_label),
                    modifier = Modifier.fillMaxWidth().testTag(InsightsTags.RESULT_UNTIL_INPUT),
                )
            }

            Text(
                text = stringResource(R.string.insights_result_source_label),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StoredProvenance.entries.forEach { source ->
                    FilterChip(
                        selected = draft.source == source,
                        onClick = { viewModel.onResultSourceChange(source) },
                        label = { Text(provenanceLabel(source.toCore())) },
                        modifier = Modifier.testTag(InsightsTags.resultSourceChip(source)),
                    )
                }
            }

            MetricCountRow(
                firstMetric = StoredMetric.LIKES,
                firstValue = draft.likesText,
                secondMetric = StoredMetric.MATCHES,
                secondValue = draft.matchesText,
                onChange = viewModel::onResultCountChange,
            )
            MetricCountRow(
                firstMetric = StoredMetric.CONVERSATIONS_STARTED,
                firstValue = draft.conversationsText,
                secondMetric = StoredMetric.DATES,
                secondValue = draft.datesText,
                onChange = viewModel::onResultCountChange,
            )
            MetricCountRow(
                firstMetric = StoredMetric.REPLIES,
                firstValue = draft.repliesText,
                secondMetric = StoredMetric.MESSAGES_SENT,
                secondValue = draft.messagesSentText,
                onChange = viewModel::onResultCountChange,
            )

            draft.error?.let { error ->
                Text(
                    text = resultErrorText(error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(InsightsTags.RESULT_ERROR),
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = viewModel::saveResultDraft,
                    enabled = !viewModel.busy,
                    modifier = Modifier.testTag(InsightsTags.RESULT_SAVE),
                ) {
                    Text(stringResource(R.string.insights_save))
                }
                OutlinedButton(
                    onClick = viewModel::cancelResultDraft,
                    modifier = Modifier.testTag(InsightsTags.RESULT_CANCEL),
                ) {
                    Text(stringResource(R.string.insights_cancel))
                }
            }
        }
    }
}

@Composable
private fun MetricCountRow(
    firstMetric: StoredMetric,
    firstValue: String,
    secondMetric: StoredMetric,
    secondValue: String,
    onChange: (StoredMetric, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = firstValue,
            onValueChange = { onChange(firstMetric, it) },
            label = { Text(metricLabel(firstMetric.toCore())) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(InsightsTags.resultMetricInput(firstMetric)),
        )
        OutlinedTextField(
            value = secondValue,
            onValueChange = { onChange(secondMetric, it) },
            label = { Text(metricLabel(secondMetric.toCore())) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(InsightsTags.resultMetricInput(secondMetric)),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersionsListCard(viewModel: InsightsViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.insights_versions_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Button(
                onClick = viewModel::startAddVersion,
                modifier = Modifier.testTag(InsightsTags.ADD_VERSION_BUTTON),
            ) {
                Text(stringResource(R.string.insights_add_version))
            }
        }

        viewModel.versions.forEach { version ->
            val summary = viewModel.summariesByVersionId[version.id]
            val selected = version.id == viewModel.selectedVersionId
            Card(
                onClick = { viewModel.selectVersion(version.id) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(InsightsTags.versionCard(version.id)),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = version.label,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(
                            R.string.insights_version_meta,
                            kindLabel(version.kind),
                            version.platform,
                            stringResource(
                                R.string.insights_live_days_value,
                                formatDays(summary?.liveDays ?: 0.0),
                            ),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    version.livePeriods.forEach { period ->
                        val rangeText = if (period.endDate.isNullOrBlank()) {
                            stringResource(R.string.insights_period_ongoing, displayDate(period.startDate))
                        } else {
                            stringResource(R.string.insights_period_range, displayDate(period.startDate), displayDate(period.endDate))
                        }
                        Text(
                            text = "$rangeText · ${provenanceLabel(period.source.toCore())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.startAddResult(version.id) },
                            modifier = Modifier.testTag(InsightsTags.versionAddResultsButton(version.id)),
                        ) {
                            Text(stringResource(R.string.insights_add_results))
                        }
                        TextButton(
                            onClick = { viewModel.startEditVersion(version.id) },
                            modifier = Modifier.testTag(InsightsTags.versionEditButton(version.id)),
                        ) {
                            Text(stringResource(R.string.insights_edit))
                        }
                        TextButton(
                            onClick = { viewModel.requestDeleteVersion(version.id) },
                            modifier = Modifier.testTag(InsightsTags.versionDeleteButton(version.id)),
                        ) {
                            Text(stringResource(R.string.insights_delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportAndComparePane(viewModel: InsightsViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (viewModel.versions.isNotEmpty() || viewModel.versionDraft != null) {
            ReportCard(viewModel = viewModel)
            CompareCard(viewModel = viewModel)
        }
        PrivacyAndResetCard(
            hasData = viewModel.versions.isNotEmpty() || viewModel.results.isNotEmpty(),
            onDeleteAll = viewModel::requestDeleteAll,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportCard(viewModel: InsightsViewModel) {
    val summary = viewModel.selectedSummary
    val entries = viewModel.selectedVersionResults
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(InsightsTags.REPORT_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.insights_report_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (summary == null) {
                Text(
                    text = stringResource(R.string.insights_report_select_prompt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            Text(
                text = "${summary.version.label} · ${summary.version.platform}",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = stringResource(
                    R.string.insights_report_exposure_line,
                    formatDays(summary.liveDays),
                    sourcesSummaryText(summary.exposureInputs),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (summary.replyRate != null && summary.replyRateInterval != null) {
                val interval = summary.replyRateInterval
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.insights_report_reply_rate_title),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = stringResource(
                                R.string.insights_report_reply_rate_value,
                                formatPercent(summary.replyRate.rate.value),
                                summary.replyRate.successes,
                                summary.replyRate.trials,
                                formatPercent(interval.lower),
                                formatPercent(interval.upper),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag(InsightsTags.REPLY_RATE_TEXT),
                        )
                        Text(
                            text = sourcesSummaryText(summary.replyRate.inputs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (summary.repliesExceedSent) {
                Text(
                    text = stringResource(R.string.insights_report_replies_exceed_sent),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (summary.metricSummaries.isEmpty()) {
                Text(
                    text = stringResource(R.string.insights_report_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                summary.metricSummaries.forEach { metricSummary ->
                    val perDay = metricSummary.perDay
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {}
                            .testTag(InsightsTags.metricRow(metricSummary.metric)),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = metricLabel(metricSummary.metric),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = if (perDay != null) {
                                stringResource(
                                    R.string.insights_report_metric_rate,
                                    metricSummary.total.count,
                                    formatRate(perDay.value),
                                    provenanceListText(perDay.inputs),
                                )
                            } else {
                                stringResource(
                                    R.string.insights_report_metric_count_only,
                                    metricSummary.total.count,
                                    sourcesSummaryText(metricSummary.total.sources),
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            if (entries.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.insights_entries_heading),
                    style = MaterialTheme.typography.titleSmall,
                )
                entries.forEach { entry ->
                    val counted = summary.countedEntryIds.contains(entry.id)
                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(InsightsTags.resultEntryRow(entry.id)),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "${stringResource(R.string.insights_period_range, displayDate(entry.fromDate), displayDate(entry.untilDate))} · ${provenanceLabel(entry.source.toCore())}",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            val countSummary = entry.counts.entries.map { (m, value) ->
                                stringResource(
                                    R.string.insights_entry_summary_item,
                                    metricLabel(m.toCore()),
                                    value,
                                )
                            }.joinToString(" · ")
                            Text(
                                text = countSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!counted) {
                                Text(
                                    text = stringResource(R.string.insights_entry_outside_live),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { viewModel.startEditResult(entry.id) },
                                    modifier = Modifier.testTag(InsightsTags.resultEntryEdit(entry.id)),
                                ) {
                                    Text(stringResource(R.string.insights_edit))
                                }
                                TextButton(
                                    onClick = { viewModel.requestDeleteResult(entry.id) },
                                    modifier = Modifier.testTag(InsightsTags.resultEntryDelete(entry.id)),
                                ) {
                                    Text(stringResource(R.string.insights_delete))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompareCard(viewModel: InsightsViewModel) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(InsightsTags.COMPARE_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.insights_compare_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (viewModel.versions.size < 2) {
                Text(
                    text = stringResource(R.string.insights_compare_need_two),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            Text(
                text = stringResource(R.string.insights_compare_baseline_label),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                viewModel.versions.forEach { version ->
                    FilterChip(
                        selected = version.id == viewModel.compareBaselineId,
                        onClick = { viewModel.selectCompareBaseline(version.id) },
                        label = { Text(version.label) },
                        modifier = Modifier.testTag(InsightsTags.compareBaselineChip(version.id)),
                    )
                }
            }

            Text(
                text = stringResource(R.string.insights_compare_candidate_label),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                viewModel.versions.forEach { version ->
                    FilterChip(
                        selected = version.id == viewModel.compareCandidateId,
                        onClick = { viewModel.selectCompareCandidate(version.id) },
                        label = { Text(version.label) },
                        modifier = Modifier.testTag(InsightsTags.compareCandidateChip(version.id)),
                    )
                }
            }

            Text(
                text = stringResource(R.string.insights_compare_metric_label),
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ComparisonTarget.entries.forEach { target ->
                    FilterChip(
                        selected = target == viewModel.compareTarget,
                        onClick = { viewModel.selectCompareTarget(target) },
                        label = { Text(compareTargetLabel(target)) },
                        modifier = Modifier.testTag(InsightsTags.compareTargetChip(target)),
                    )
                }
            }

            val summary = viewModel.comparisonSummary
            if (summary != null) {
                val comparison = summary.comparison
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = verdictLabel(comparison.verdict),
                            style = MaterialTheme.typography.titleMedium,
                            color = when (comparison.verdict) {
                                Verdict.BETTER -> MaterialTheme.colorScheme.primary
                                Verdict.WORSE -> MaterialTheme.colorScheme.error
                                Verdict.NO_CLEAR_DIFFERENCE,
                                Verdict.NOT_ENOUGH_DATA,
                                -> MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.testTag(InsightsTags.COMPARE_VERDICT),
                        )
                        val baselineEstimate = comparison.baseline
                        val candidateEstimate = comparison.candidate
                        if (baselineEstimate != null && candidateEstimate != null) {
                            val formatVal: (Double) -> String = if (summary.target == ComparisonTarget.REPLY_RATE) {
                                ::formatPercent
                            } else {
                                { "${formatRate(it)}/day" }
                            }
                            Text(
                                text = stringResource(
                                    R.string.insights_compare_rates_line,
                                    formatVal(baselineEstimate.value),
                                    formatVal(candidateEstimate.value),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            text = reasonText(
                                reason = comparison.reason,
                                additionalDays = comparison.additionalDays,
                                additionalTrials = comparison.additionalTrials,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag(InsightsTags.COMPARE_REASON),
                        )
                        Text(
                            text = adviceText(comparison.advice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(InsightsTags.COMPARE_ADVICE),
                        )
                        Text(
                            text = sourcesSummaryText(comparison.inputs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(InsightsTags.COMPARE_SOURCES),
                        )
                        HorizontalDivider()
                        Text(
                            text = stringResource(R.string.insights_compare_caveat),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(InsightsTags.COMPARE_CAVEAT),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyAndResetCard(
    hasData: Boolean,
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
                text = stringResource(R.string.insights_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasData) {
                OutlinedButton(
                    onClick = onDeleteAll,
                    modifier = Modifier.testTag(InsightsTags.DELETE_ALL),
                ) {
                    Text(stringResource(R.string.insights_delete_all))
                }
            }
        }
    }
}

@Composable
private fun DeleteConfirmationDialog(
    pending: PendingDelete,
    viewModel: InsightsViewModel,
) {
    val (title, body) = when (pending) {
        is PendingDelete.Version -> {
            val label = viewModel.versions.firstOrNull { it.id == pending.versionId }?.label.orEmpty()
            stringResource(R.string.insights_confirm_delete_version_title) to
                stringResource(R.string.insights_confirm_delete_version_body, label)
        }

        is PendingDelete.LivePeriod -> {
            stringResource(R.string.insights_confirm_delete_period_title) to
                stringResource(R.string.insights_confirm_delete_period_body)
        }

        is PendingDelete.Result -> {
            val entry = viewModel.results.firstOrNull { it.id == pending.resultId }
            stringResource(R.string.insights_confirm_delete_result_title) to
                stringResource(
                    R.string.insights_confirm_delete_result_body,
                    displayDate(entry?.fromDate),
                    displayDate(entry?.untilDate),
                )
        }

        PendingDelete.All -> {
            stringResource(R.string.insights_confirm_delete_all_title) to
                stringResource(R.string.insights_confirm_delete_all_body)
        }
    }

    AlertDialog(
        onDismissRequest = viewModel::dismissPendingDelete,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            Button(
                onClick = viewModel::confirmPendingDelete,
                modifier = Modifier.testTag(InsightsTags.CONFIRM_DELETE_BUTTON),
            ) {
                Text(stringResource(R.string.insights_confirm_delete_button))
            }
        },
        dismissButton = {
            TextButton(
                onClick = viewModel::dismissPendingDelete,
                modifier = Modifier.testTag(InsightsTags.CANCEL_DELETE_BUTTON),
            ) {
                Text(stringResource(R.string.insights_cancel))
            }
        },
    )
}

@Composable
private fun kindLabel(kind: StoredAssetKind): String = when (kind) {
    StoredAssetKind.PHOTO_SET -> stringResource(R.string.insights_kind_photo_set)
    StoredAssetKind.BIO -> stringResource(R.string.insights_kind_bio)
    StoredAssetKind.PROMPT_ANSWERS -> stringResource(R.string.insights_kind_prompt_answers)
    StoredAssetKind.OPENER_STYLE -> stringResource(R.string.insights_kind_opener_style)
}

@Composable
private fun provenanceLabel(provenance: Provenance): String = when (provenance) {
    Provenance.ACTUAL -> stringResource(R.string.insights_source_actual)
    Provenance.USER_REPORTED -> stringResource(R.string.insights_source_user_reported)
    Provenance.ESTIMATED -> stringResource(R.string.insights_source_estimated)
}

@Composable
private fun provenanceListText(sources: Set<Provenance>): String {
    val ordered = listOf(Provenance.ACTUAL, Provenance.USER_REPORTED, Provenance.ESTIMATED)
        .filter { it in sources }
    return ordered.map { provenanceLabel(it) }.joinToString(", ")
}

@Composable
private fun sourcesSummaryText(sources: Set<Provenance>): String = when {
    sources.isEmpty() -> stringResource(R.string.insights_sources_none)
    sources.size == 1 -> stringResource(R.string.insights_sources_prefix, provenanceListText(sources))
    else -> stringResource(R.string.insights_sources_mixed_prefix, provenanceListText(sources))
}

@Composable
private fun metricLabel(metric: Metric): String = when (metric) {
    Metric.LIKES -> stringResource(R.string.insights_metric_likes)
    Metric.MATCHES -> stringResource(R.string.insights_metric_matches)
    Metric.CONVERSATIONS_STARTED -> stringResource(R.string.insights_metric_conversations)
    Metric.DATES -> stringResource(R.string.insights_metric_dates)
    Metric.REPLIES -> stringResource(R.string.insights_metric_replies)
    Metric.MESSAGES_SENT -> stringResource(R.string.insights_metric_messages_sent)
}

@Composable
private fun compareTargetLabel(target: ComparisonTarget): String = when (target) {
    ComparisonTarget.REPLY_RATE -> stringResource(R.string.insights_target_reply_rate)
    ComparisonTarget.MATCHES_PER_DAY -> stringResource(R.string.insights_target_matches)
    ComparisonTarget.LIKES_PER_DAY -> stringResource(R.string.insights_target_likes)
    ComparisonTarget.CONVERSATIONS_PER_DAY -> stringResource(R.string.insights_target_conversations)
    ComparisonTarget.DATES_PER_DAY -> stringResource(R.string.insights_target_dates)
    ComparisonTarget.REPLIES_PER_DAY -> stringResource(R.string.insights_target_replies)
    ComparisonTarget.MESSAGES_PER_DAY -> stringResource(R.string.insights_target_messages)
}

@Composable
private fun verdictLabel(verdict: Verdict): String = when (verdict) {
    Verdict.BETTER -> stringResource(R.string.insights_verdict_better)
    Verdict.WORSE -> stringResource(R.string.insights_verdict_worse)
    Verdict.NO_CLEAR_DIFFERENCE -> stringResource(R.string.insights_verdict_no_clear)
    Verdict.NOT_ENOUGH_DATA -> stringResource(R.string.insights_verdict_not_enough)
}

@Composable
private fun reasonText(
    reason: Reason,
    additionalDays: Int?,
    additionalTrials: Long?,
): String = when (reason) {
    Reason.MISSING_MEASUREMENTS -> stringResource(R.string.insights_reason_missing)
    Reason.DIFFERENT_CONTEXTS -> stringResource(R.string.insights_reason_different_contexts)
    Reason.OVERLAPPING_PERIODS -> stringResource(R.string.insights_reason_overlapping)
    Reason.SHORT_EXPOSURE -> if (additionalDays != null && additionalDays > 0) {
        stringResource(R.string.insights_reason_short_exposure_days, additionalDays)
    } else {
        stringResource(R.string.insights_reason_short_exposure)
    }

    Reason.SMALL_SAMPLE -> if (additionalTrials != null && additionalTrials > 0L) {
        stringResource(R.string.insights_reason_small_sample_trials, additionalTrials)
    } else {
        stringResource(R.string.insights_reason_small_sample)
    }

    Reason.SMALL_EFFECT -> stringResource(R.string.insights_reason_small_effect)
    Reason.UNCERTAIN -> stringResource(R.string.insights_reason_uncertain)
    Reason.HIGHER_RATE -> stringResource(R.string.insights_reason_higher_rate)
    Reason.LOWER_RATE -> stringResource(R.string.insights_reason_lower_rate)
}

@Composable
private fun adviceText(advice: Advice): String = when (advice) {
    Advice.KEEP_CANDIDATE -> stringResource(R.string.insights_advice_keep_candidate)
    Advice.KEEP_BASELINE -> stringResource(R.string.insights_advice_keep_baseline)
    Advice.KEEP_MEASURING -> stringResource(R.string.insights_advice_keep_measuring)
    Advice.CHECK_INPUTS -> stringResource(R.string.insights_advice_check_inputs)
}

@Composable
private fun versionErrorText(error: VersionFormError): String = when (error) {
    VersionFormError.MISSING_NAME -> stringResource(R.string.insights_error_missing_name)
    VersionFormError.MISSING_APP -> stringResource(R.string.insights_error_missing_app)
    VersionFormError.MISSING_PERIOD -> stringResource(R.string.insights_error_missing_period)
    VersionFormError.INVALID_DATE -> stringResource(R.string.insights_error_invalid_date)
    VersionFormError.END_BEFORE_START -> stringResource(R.string.insights_error_end_before_start)
}

@Composable
private fun resultErrorText(error: ResultFormError): String = when (error) {
    ResultFormError.INVALID_DATE -> stringResource(R.string.insights_error_invalid_date)
    ResultFormError.END_BEFORE_START -> stringResource(R.string.insights_error_end_before_start)
    ResultFormError.OUTSIDE_LIVE_DATES -> stringResource(R.string.insights_error_outside_live)
    ResultFormError.INVALID_NUMBER -> stringResource(R.string.insights_error_invalid_number)
    ResultFormError.NO_COUNTS_ENTERED -> stringResource(R.string.insights_error_no_counts)
}

private fun formatDays(days: Double): String {
    val rounded = days.roundToInt()
    return if (abs(days - rounded) < 0.05) {
        rounded.toString()
    } else {
        String.format(Locale.getDefault(), "%.1f", days)
    }
}

private fun formatRate(value: Double): String =
    String.format(Locale.getDefault(), "%.2f", value)

private fun formatPercent(fraction: Double): String =
    "${(fraction * 100.0).roundToInt()}%"

@Composable
private fun displayDate(raw: String?): String {
    val day = InsightsDates.parse(raw.orEmpty()) ?: return raw.orEmpty()
    return dateLabel(day)
}
