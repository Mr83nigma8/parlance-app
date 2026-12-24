package app.parlance.feature.topics

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.model.ConnectionId
import app.parlance.core.topics.TopicPrompt
import app.parlance.core.topics.TopicStage
import app.parlance.core.topics.TopicTone
import java.util.Locale

/** Test tags for Things to talk about UI tests. */
internal object TopicsTags {
    const val BACK = "topics_back"
    const val NOTICE = "topics_notice"
    const val STARTING_POINTS_NOTE = "topics_starting_points_note"
    const val UNREADABLE_BANNER = "topics_unreadable_banner"
    const val UNREADABLE_RESET = "topics_unreadable_reset"
    const val PERSON_ANYONE = "topics_person_anyone"
    const val PERSON_MATCHED_TEXT = "topics_person_matched_text"
    const val SURPRISE_ME = "topics_surprise_me"
    const val SHOW_MORE = "topics_show_more"
    const val TAB_BROWSE = "topics_tab_browse"
    const val TAB_SAVED = "topics_tab_saved"
    const val TAB_USED = "topics_tab_used"
    const val DELETE_ALL = "topics_delete_all"
    const val CONFIRM_DELETE = "topics_confirm_delete"
    const val CANCEL_DELETE = "topics_cancel_delete"

    fun personChip(id: ConnectionId): String = "topics_person_${id.value}"
    fun stageChip(stage: TopicStage?): String = "topics_stage_${stage?.name ?: "ANY"}"
    fun toneChip(tone: TopicTone?): String = "topics_tone_${tone?.name ?: "ANY"}"
    fun tagChip(tag: String): String = "topics_tag_$tag"
    fun promptCard(id: String): String = "topics_prompt_$id"
    fun copyButton(id: String): String = "topics_copy_$id"
    fun saveButton(id: String): String = "topics_save_$id"
    fun usedButton(id: String): String = "topics_used_$id"
    fun restoreButton(id: String): String = "topics_restore_$id"
    fun askMyWayButton(id: String): String = "topics_ask_$id"
}

/**
 * Things to talk about screen (issue #166): browse curated `:core:topics` prompts by interest,
 * stage, tone, Surprise me, or one person's confirmed X Vault interests.
 *
 * [onUseInReply] receives the prompt text and the selected person's [ConnectionId] (if any) when
 * the owner taps "Ask it my way". One column on the Fold8 cover screen; two panes from 600 dp.
 */
@Composable
fun TopicsScreen(
    onBack: () -> Unit,
    onUseInReply: (text: String, connectionId: ConnectionId?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    TopicsContent(
        onBack = onBack,
        onUseInReply = onUseInReply,
        viewModel = hiltViewModel(),
        modifier = modifier,
    )
}

@Composable
internal fun TopicsContent(
    onBack: () -> Unit,
    onUseInReply: (text: String, connectionId: ConnectionId?) -> Unit,
    viewModel: TopicsViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboardLabel = stringResource(R.string.topics_clipboard_label)
    val copyToClipboard: (String) -> Unit = { text ->
        val clip = ClipData.newPlainText(clipboardLabel, text).apply {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                description.extras = android.os.PersistableBundle().apply {
                    putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }
        try {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
            viewModel.onCopiedPrompt()
        } catch (_: SecurityException) {
            // Focus can shift momentarily during multi-window or fold transitions.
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
            TopicsTopBar(onBack = onBack)
            if (viewModel.busy || !viewModel.loaded || viewModel.loadingPersonInterests) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (viewModel.storageUnreadable) {
                UnreadableTopicsBanner(
                    onDeleteAll = viewModel::requestDeleteAll,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                AdaptivePanes(
                    first = { FiltersPane(viewModel = viewModel) },
                    second = {
                        PromptsPane(
                            viewModel = viewModel,
                            onCopy = copyToClipboard,
                            onUseInReply = onUseInReply,
                        )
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

    if (viewModel.confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteAll,
            title = { Text(stringResource(R.string.topics_confirm_delete_all_title)) },
            text = { Text(stringResource(R.string.topics_confirm_delete_all_body)) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmDeleteAllMarks,
                    modifier = Modifier.testTag(TopicsTags.CONFIRM_DELETE),
                ) {
                    Text(stringResource(R.string.topics_confirm_delete_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissDeleteAll,
                    modifier = Modifier.testTag(TopicsTags.CANCEL_DELETE),
                ) {
                    Text(stringResource(R.string.topics_cancel))
                }
            },
        )
    }
}

@Composable
private fun TopicsTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag(TopicsTags.BACK),
        ) {
            Icon(
                painter = painterResource(R.drawable.topics_ic_back),
                contentDescription = stringResource(R.string.topics_back),
            )
        }
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = stringResource(R.string.topics_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.topics_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnreadableTopicsBanner(
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TopicsTags.UNREADABLE_BANNER),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.topics_unreadable_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = stringResource(R.string.topics_unreadable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Button(
                onClick = onDeleteAll,
                modifier = Modifier.testTag(TopicsTags.UNREADABLE_RESET),
            ) {
                Text(stringResource(R.string.topics_unreadable_reset))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FiltersPane(viewModel: TopicsViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        viewModel.notice?.let { notice ->
            TopicsNoticeCard(notice = notice, onDismiss = viewModel::dismissNotice)
        }

        // Person selector (optional)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.topics_person_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                if (viewModel.peopleUnavailable) {
                    Text(
                        text = stringResource(R.string.topics_people_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = viewModel.selectedPerson == null,
                            onClick = { viewModel.selectPerson(null) },
                            label = { Text(stringResource(R.string.topics_person_anyone)) },
                            modifier = Modifier.testTag(TopicsTags.PERSON_ANYONE),
                        )
                        viewModel.people.forEach { person ->
                            FilterChip(
                                selected = viewModel.selectedPerson?.id == person.id,
                                onClick = { viewModel.selectPerson(person) },
                                label = { Text(person.displayLabel()) },
                                modifier = Modifier.testTag(TopicsTags.personChip(person.id)),
                            )
                        }
                    }
                }

                viewModel.selectedPerson?.let { person ->
                    val statusText = when {
                        viewModel.personInterestsFailed ->
                            stringResource(R.string.topics_person_load_failed, person.displayLabel())

                        viewModel.matchedInterests.isNotEmpty() -> {
                            val tagNames = viewModel.matchedInterests
                                .map { formatTagName(it.tag) }
                                .distinct()
                                .joinToString(", ")
                            stringResource(R.string.topics_person_matched_for, person.displayLabel(), tagNames)
                        }

                        !viewModel.loadingPersonInterests ->
                            stringResource(R.string.topics_person_no_matches, person.displayLabel())

                        else -> null
                    }
                    if (statusText != null) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(TopicsTags.PERSON_MATCHED_TEXT),
                        )
                    }
                }
            }
        }

        // Stage, Tone, Interest filters + Surprise me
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
                        text = stringResource(R.string.topics_filters_heading),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Button(
                        onClick = viewModel::surpriseMe,
                        modifier = Modifier.testTag(TopicsTags.SURPRISE_ME),
                    ) {
                        Text(stringResource(R.string.topics_surprise_me))
                    }
                }

                Text(
                    text = stringResource(R.string.topics_stage_label),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = viewModel.selectedStage == null,
                        onClick = { viewModel.selectStage(null) },
                        label = { Text(stringResource(R.string.topics_any)) },
                        modifier = Modifier.testTag(TopicsTags.stageChip(null)),
                    )
                    TopicStage.entries.forEach { stage ->
                        FilterChip(
                            selected = viewModel.selectedStage == stage,
                            onClick = { viewModel.selectStage(stage) },
                            label = { Text(stageLabel(stage)) },
                            modifier = Modifier.testTag(TopicsTags.stageChip(stage)),
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.topics_tone_label),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = viewModel.selectedTone == null,
                        onClick = { viewModel.selectTone(null) },
                        label = { Text(stringResource(R.string.topics_any)) },
                        modifier = Modifier.testTag(TopicsTags.toneChip(null)),
                    )
                    TopicTone.entries.forEach { tone ->
                        FilterChip(
                            selected = viewModel.selectedTone == tone,
                            onClick = { viewModel.selectTone(tone) },
                            label = { Text(toneLabel(tone)) },
                            modifier = Modifier.testTag(TopicsTags.toneChip(tone)),
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.topics_interest_label),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    viewModel.allTags.forEach { tag ->
                        FilterChip(
                            selected = tag in viewModel.selectedTags,
                            onClick = { viewModel.toggleTag(tag) },
                            label = { Text(formatTagName(tag)) },
                            modifier = Modifier.testTag(TopicsTags.tagChip(tag)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicsNoticeCard(
    notice: TopicsNotice,
    onDismiss: () -> Unit,
) {
    val msgRes = when (notice) {
        TopicsNotice.COPIED -> R.string.topics_notice_copied
        TopicsNotice.SAVED -> R.string.topics_notice_saved
        TopicsNotice.UNSAVED -> R.string.topics_notice_unsaved
        TopicsNotice.MARKED_USED -> R.string.topics_notice_used
        TopicsNotice.RESTORED_USED -> R.string.topics_notice_restored
        TopicsNotice.DELETED_ALL -> R.string.topics_notice_deleted_all
        TopicsNotice.SAVE_FAILED -> R.string.topics_notice_save_failed
        TopicsNotice.DELETE_FAILED -> R.string.topics_notice_delete_failed
    }
    val isError = notice == TopicsNotice.SAVE_FAILED || notice == TopicsNotice.DELETE_FAILED
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TopicsTags.NOTICE)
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
                Text(stringResource(R.string.topics_notice_dismiss))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptsPane(
    viewModel: TopicsViewModel,
    onCopy: (String) -> Unit,
    onUseInReply: (String, ConnectionId?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Text(
                text = stringResource(R.string.topics_starting_points_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .padding(12.dp)
                    .testTag(TopicsTags.STARTING_POINTS_NOTE),
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = viewModel.activeTab == TopicsTab.BROWSE,
                onClick = { viewModel.selectTab(TopicsTab.BROWSE) },
                label = { Text(stringResource(R.string.topics_tab_browse)) },
                modifier = Modifier.testTag(TopicsTags.TAB_BROWSE),
            )
            FilterChip(
                selected = viewModel.activeTab == TopicsTab.SAVED,
                onClick = { viewModel.selectTab(TopicsTab.SAVED) },
                label = { Text(stringResource(R.string.topics_tab_saved, viewModel.savedPrompts.size)) },
                modifier = Modifier.testTag(TopicsTags.TAB_SAVED),
            )
            FilterChip(
                selected = viewModel.activeTab == TopicsTab.USED,
                onClick = { viewModel.selectTab(TopicsTab.USED) },
                label = { Text(stringResource(R.string.topics_tab_used, viewModel.usedPrompts.size)) },
                modifier = Modifier.testTag(TopicsTags.TAB_USED),
            )
        }

        val shown = when (viewModel.activeTab) {
            TopicsTab.BROWSE -> viewModel.suggestions
            TopicsTab.SAVED -> viewModel.savedPrompts
            TopicsTab.USED -> viewModel.usedPrompts
        }

        if (shown.isEmpty()) {
            val emptyRes = when (viewModel.activeTab) {
                TopicsTab.BROWSE -> R.string.topics_empty_browse
                TopicsTab.SAVED -> R.string.topics_empty_saved
                TopicsTab.USED -> R.string.topics_empty_used
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Text(
                    text = stringResource(emptyRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            shown.forEach { prompt ->
                PromptItemCard(
                    prompt = prompt,
                    isSaved = viewModel.isSaved(prompt.id),
                    isUsedTab = viewModel.activeTab == TopicsTab.USED,
                    onCopy = { onCopy(prompt.text) },
                    onToggleSave = { viewModel.toggleSaved(prompt.id) },
                    onMarkUsed = { viewModel.markUsed(prompt.id) },
                    onRestoreUsed = { viewModel.unmarkUsed(prompt.id) },
                    onAskMyWay = { onUseInReply(prompt.text, viewModel.selectedPerson?.id) },
                )
            }
        }

        if (viewModel.activeTab == TopicsTab.BROWSE && viewModel.suggestions.isNotEmpty()) {
            OutlinedButton(
                onClick = viewModel::showMore,
                modifier = Modifier.testTag(TopicsTags.SHOW_MORE),
            ) {
                Text(stringResource(R.string.topics_show_more))
            }
        }

        val hasMarks = viewModel.marks.savedByKey.isNotEmpty() || viewModel.marks.usedByKey.isNotEmpty()
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.topics_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (hasMarks) {
                    OutlinedButton(
                        onClick = viewModel::requestDeleteAll,
                        modifier = Modifier.testTag(TopicsTags.DELETE_ALL),
                    ) {
                        Text(stringResource(R.string.topics_delete_all))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptItemCard(
    prompt: TopicPrompt,
    isSaved: Boolean,
    isUsedTab: Boolean,
    onCopy: () -> Unit,
    onToggleSave: () -> Unit,
    onMarkUsed: () -> Unit,
    onRestoreUsed: () -> Unit,
    onAskMyWay: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TopicsTags.promptCard(prompt.id)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = prompt.text,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "${stageLabel(prompt.stage)} · ${toneLabel(prompt.tone)} · ${prompt.tags.joinToString(", ", transform = ::formatTagName)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = onAskMyWay,
                    modifier = Modifier.testTag(TopicsTags.askMyWayButton(prompt.id)),
                ) {
                    Text(stringResource(R.string.topics_action_ask_my_way))
                }
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier.testTag(TopicsTags.copyButton(prompt.id)),
                ) {
                    Text(stringResource(R.string.topics_action_copy))
                }
                TextButton(
                    onClick = onToggleSave,
                    modifier = Modifier.testTag(TopicsTags.saveButton(prompt.id)),
                ) {
                    Text(
                        stringResource(
                            if (isSaved) R.string.topics_action_saved else R.string.topics_action_save,
                        ),
                    )
                }
                if (isUsedTab) {
                    TextButton(
                        onClick = onRestoreUsed,
                        modifier = Modifier.testTag(TopicsTags.restoreButton(prompt.id)),
                    ) {
                        Text(stringResource(R.string.topics_action_restore))
                    }
                } else {
                    TextButton(
                        onClick = onMarkUsed,
                        modifier = Modifier.testTag(TopicsTags.usedButton(prompt.id)),
                    ) {
                        Text(stringResource(R.string.topics_action_used))
                    }
                }
            }
        }
    }
}

@Composable
private fun stageLabel(stage: TopicStage): String = when (stage) {
    TopicStage.FIRST_MESSAGE -> stringResource(R.string.topics_stage_first)
    TopicStage.GETTING_TO_KNOW -> stringResource(R.string.topics_stage_getting)
    TopicStage.DEEPER -> stringResource(R.string.topics_stage_deeper)
    TopicStage.DATE_PREP -> stringResource(R.string.topics_stage_date_prep)
}

@Composable
private fun toneLabel(tone: TopicTone): String = when (tone) {
    TopicTone.PLAYFUL -> stringResource(R.string.topics_tone_playful)
    TopicTone.CURIOUS -> stringResource(R.string.topics_tone_curious)
    TopicTone.WARM -> stringResource(R.string.topics_tone_warm)
}

private fun formatTagName(tag: String): String =
    tag.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
