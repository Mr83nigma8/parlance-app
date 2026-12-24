package app.parlance.feature.help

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth

/** Test tags for in-app Help UI tests (issue #191). */
internal object HelpTags {
    const val BACK = "help_back"
    const val SEARCH_INPUT = "help_search_input"
    const val SEARCH_CLEAR = "help_search_clear"
    const val TAB_FEATURES = "help_tab_features"
    const val TAB_TROUBLESHOOTING = "help_tab_troubleshooting"
    const val NO_RESULTS = "help_no_results"
    const val DETAIL_CARD = "help_detail_card"
    const val LEAVES_PHONE = "help_leaves_phone"
    const val NEVER_LEAVES_PHONE = "help_never_leaves_phone"
    const val OPEN_FEATURE = "help_open_feature"
    const val OFFLINE_NOTE = "help_offline_note"

    fun featureItem(target: HelpTarget): String = "help_feature_${target.name}"
    fun troubleshootingItem(id: String): String = "help_trouble_$id"
}

private enum class HelpSectionTab {
    FEATURES,
    TROUBLESHOOTING,
}

private sealed interface HelpSelection {
    data class Feature(val target: HelpTarget) : HelpSelection
    data class Problem(val id: String) : HelpSelection
}

/**
 * In-app Help screen (issue #191): plain-language offline guide to every Parlance feature, live
 * search, and a "Something isn't working" section covering common setup and Fold8 issues.
 *
 * One column on the Galaxy Z Fold8's cover screen; two side-by-side panes from 600 dp.
 * Keeps search text and selected page in memory across fold/unfold without saved state.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HelpScreen(
    onBack: () -> Unit,
    onOpen: (HelpTarget) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeTab by remember { mutableStateOf(HelpSectionTab.FEATURES) }
    var selection by remember { mutableStateOf<HelpSelection>(HelpSelection.Feature(HelpTarget.REPLY)) }

    val matchingPages = remember(searchQuery) { HelpGuide.searchPages(searchQuery) }
    val matchingProblems = remember(searchQuery) { HelpGuide.searchTroubleshooting(searchQuery) }
    val isSearching = searchQuery.isNotBlank()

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
            HelpTopBar(onBack = onBack)
            AdaptivePanes(
                first = {
                    HelpBrowsePane(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        activeTab = activeTab,
                        onTabSelect = { tab ->
                            activeTab = tab
                            if (tab == HelpSectionTab.FEATURES && selection !is HelpSelection.Feature) {
                                selection = HelpSelection.Feature(HelpTarget.REPLY)
                            } else if (tab == HelpSectionTab.TROUBLESHOOTING && selection !is HelpSelection.Problem) {
                                selection = HelpSelection.Problem(HelpGuide.troubleshooting.first().id)
                            }
                        },
                        isSearching = isSearching,
                        matchingPages = matchingPages,
                        matchingProblems = matchingProblems,
                        selection = selection,
                        onSelectFeature = { target ->
                            selection = HelpSelection.Feature(target)
                        },
                        onSelectProblem = { id ->
                            selection = HelpSelection.Problem(id)
                        },
                    )
                },
                second = {
                    HelpDetailPane(
                        selection = selection,
                        onOpen = onOpen,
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

@Composable
private fun HelpTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag(HelpTags.BACK),
        ) {
            Icon(
                painter = painterResource(R.drawable.help_ic_back),
                contentDescription = stringResource(R.string.help_back),
            )
        }
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = stringResource(R.string.help_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.help_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HelpBrowsePane(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    activeTab: HelpSectionTab,
    onTabSelect: (HelpSectionTab) -> Unit,
    isSearching: Boolean,
    matchingPages: List<HelpFeaturePage>,
    matchingProblems: List<TroubleshootingTopic>,
    selection: HelpSelection,
    onSelectFeature: (HelpTarget) -> Unit,
    onSelectProblem: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    label = { Text(stringResource(R.string.help_search_label)) },
                    placeholder = { Text(stringResource(R.string.help_search_hint)) },
                    singleLine = true,
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            TextButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.testTag(HelpTags.SEARCH_CLEAR),
                            ) {
                                Text(stringResource(R.string.help_search_clear))
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(HelpTags.SEARCH_INPUT),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = activeTab == HelpSectionTab.FEATURES,
                        onClick = { onTabSelect(HelpSectionTab.FEATURES) },
                        label = { Text(stringResource(R.string.help_tab_features)) },
                        modifier = Modifier.testTag(HelpTags.TAB_FEATURES),
                    )
                    FilterChip(
                        selected = activeTab == HelpSectionTab.TROUBLESHOOTING,
                        onClick = { onTabSelect(HelpSectionTab.TROUBLESHOOTING) },
                        label = { Text(stringResource(R.string.help_tab_troubleshooting)) },
                        modifier = Modifier.testTag(HelpTags.TAB_TROUBLESHOOTING),
                    )
                }
            }
        }

        if (isSearching && matchingPages.isEmpty() && matchingProblems.isEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HelpTags.NO_RESULTS),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Text(
                    text = stringResource(R.string.help_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            return
        }

        val showFeatures = isSearching || activeTab == HelpSectionTab.FEATURES
        val showTroubleshooting = isSearching || activeTab == HelpSectionTab.TROUBLESHOOTING

        if (showFeatures && matchingPages.isNotEmpty()) {
            HelpGroup.entries.forEach { group ->
                val inGroup = matchingPages.filter { it.group == group }
                if (inGroup.isNotEmpty()) {
                    Text(
                        text = groupLabel(group),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .semantics { heading() },
                    )
                    inGroup.forEach { page ->
                        val isSelected = selection == HelpSelection.Feature(page.target)
                        Card(
                            onClick = { onSelectFeature(page.target) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(HelpTags.featureItem(page.target)),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(text = page.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = page.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showTroubleshooting && matchingProblems.isNotEmpty()) {
            Text(
                text = stringResource(R.string.help_tab_troubleshooting),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .semantics { heading() },
            )
            matchingProblems.forEach { topic ->
                val isSelected = selection == HelpSelection.Problem(topic.id)
                Card(
                    onClick = { onSelectProblem(topic.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(HelpTags.troubleshootingItem(topic.id)),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(text = topic.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = topic.cause,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpDetailPane(
    selection: HelpSelection,
    onOpen: (HelpTarget) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when (selection) {
            is HelpSelection.Feature -> {
                val page = HelpGuide.pageFor(selection.target)
                FeatureDetailCard(page = page, onOpen = { onOpen(page.target) })
            }

            is HelpSelection.Problem -> {
                val topic = HelpGuide.troubleshooting.firstOrNull { it.id == selection.id }
                if (topic != null) {
                    TroubleshootingDetailCard(topic = topic, onOpen = { onOpen(topic.relatedTarget) })
                } else {
                    Text(
                        text = stringResource(R.string.help_select_prompt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Text(
                text = stringResource(R.string.help_offline_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(16.dp)
                    .testTag(HelpTags.OFFLINE_NOTE),
            )
        }
    }
}

@Composable
private fun FeatureDetailCard(
    page: HelpFeaturePage,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HelpTags.DETAIL_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = page.title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.help_what_for_heading),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = page.summary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.help_steps_heading),
                    style = MaterialTheme.typography.labelLarge,
                )
                page.steps.forEachIndexed { idx, step ->
                    Text(
                        text = "${idx + 1}. $step",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider()
            OutlinedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HelpTags.LEAVES_PHONE),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.help_leaves_phone_heading),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = page.leavesPhone,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(HelpTags.NEVER_LEAVES_PHONE),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.help_never_leaves_heading),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = page.neverLeavesPhone,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = onOpen,
                modifier = Modifier.testTag(HelpTags.OPEN_FEATURE),
            ) {
                Text(stringResource(R.string.help_open_feature, page.title))
            }
        }
    }
}

@Composable
private fun TroubleshootingDetailCard(
    topic: TroubleshootingTopic,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HelpTags.DETAIL_CARD),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = topic.title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.help_cause_heading),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = topic.cause,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.help_fix_steps_heading),
                    style = MaterialTheme.typography.labelLarge,
                )
                topic.steps.forEachIndexed { idx, step ->
                    Text(
                        text = "${idx + 1}. $step",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            HorizontalDivider()
            Button(
                onClick = onOpen,
                modifier = Modifier.testTag(HelpTags.OPEN_FEATURE),
            ) {
                Text(stringResource(R.string.help_open_feature, topic.relatedFeatureName))
            }
        }
    }
}

@Composable
private fun groupLabel(group: HelpGroup): String = when (group) {
    HelpGroup.CHATS -> stringResource(R.string.help_group_chats)
    HelpGroup.DATES -> stringResource(R.string.help_group_dates)
    HelpGroup.PROFILE -> stringResource(R.string.help_group_profile)
    HelpGroup.APP -> stringResource(R.string.help_group_app)
}
