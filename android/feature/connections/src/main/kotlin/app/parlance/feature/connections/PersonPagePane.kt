package app.parlance.feature.connections

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance

/**
 * One person's page. Everything on it comes from [page], which was read in one vault request bound
 * to this person, so nothing about anyone else can appear here.
 */
@Composable
internal fun PersonPagePane(
    page: PersonPage,
    busy: Boolean,
    canMerge: Boolean,
    scrollState: ScrollState,
    viewModel: PeopleViewModel,
    onAddRecording: ((ConnectionId) -> Unit)? = null,
) {
    val now = System.currentTimeMillis()
    Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState).testTag(PeopleTags.PERSON_PAGE)) {
        Column(
            modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = page.name,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() }.testTag(PeopleTags.PERSON_NAME),
                )
                Text(
                    text = stringResource(R.string.people_updated, relativeTime(page.updatedAt, now)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = viewModel::onRename, enabled = !busy, modifier = Modifier.testTag(PeopleTags.EDIT_NAME)) {
                    Text(stringResource(R.string.people_edit_name))
                }
            }
            if (onAddRecording != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = { onAddRecording(page.id) },
                        enabled = !busy,
                        modifier = Modifier.testTag(PeopleTags.ADD_RECORDING),
                    ) {
                        Text(stringResource(R.string.people_add_recording))
                    }
                    Text(
                        text = stringResource(R.string.people_add_recording_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            LinksSection(page = page, busy = busy, viewModel = viewModel)
            DetailCategories.ordered.forEach { category ->
                val facts = page.facts.filter { it.category == category }
                if (facts.isNotEmpty()) DetailSection(category = category, facts = facts, busy = busy, viewModel = viewModel)
            }
            AddDetailSection(page = page, busy = busy, onAdd = viewModel::onAddDetail)
            SamePersonSection(
                busy = busy,
                canMerge = canMerge,
                canSplit = page.facts.isNotEmpty() || page.links.isNotEmpty(),
                viewModel = viewModel,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = viewModel::onDeletePerson,
                    enabled = !busy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag(PeopleTags.DELETE_PERSON),
                ) {
                    Text(stringResource(R.string.people_delete_person))
                }
                Text(
                    text = stringResource(R.string.people_delete_person_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

/** The person's confirmed handles. A handle gets here only through Link a handle and its confirm screen. */
@Composable
private fun LinksSection(page: PersonPage, busy: Boolean, viewModel: PeopleViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.people_links_title))
        if (page.links.isEmpty()) {
            Text(
                text = stringResource(R.string.people_links_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        page.links.forEach { link ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.people_link_line, platformName(link.channel), link.handle),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { viewModel.onUnlink(link.id) },
                    enabled = !busy,
                    modifier = Modifier.testTag(PeopleTags.unlink(link.id)),
                ) {
                    Text(stringResource(R.string.people_unlink))
                }
            }
        }
        OutlinedButton(onClick = viewModel::onStartLink, enabled = !busy, modifier = Modifier.testTag(PeopleTags.LINK_START)) {
            Text(stringResource(R.string.people_link_handle))
        }
    }
}

@Composable
private fun DetailSection(category: FactCategory, facts: List<Fact>, busy: Boolean, viewModel: PeopleViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag(PeopleTags.section(category))) {
        SectionTitle(stringResource(DetailCategories.title(category)))
        facts.forEach { fact -> DetailItem(fact = fact, busy = busy, viewModel = viewModel) }
    }
}

/** One detail: its text, where it came from, whether it's confirmed, and what can be done with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailItem(fact: Fact, busy: Boolean, viewModel: PeopleViewModel) {
    OutlinedCard(modifier = Modifier.fillMaxWidth().testTag(PeopleTags.detail(fact.id))) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = fact.text, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(R.string.people_detail_meta, sourceLabel(fact.provenance), statusLabel(fact.confirmed)),
                style = MaterialTheme.typography.labelMedium,
                color = if (fact.confirmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary,
            )
            if (!fact.confirmed) {
                Text(text = stringResource(R.string.people_unconfirmed_note), style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!fact.confirmed) {
                    Button(
                        onClick = { viewModel.onConfirmDetail(fact.id) },
                        enabled = !busy,
                        modifier = Modifier.testTag(PeopleTags.confirmDetail(fact.id)),
                    ) {
                        Text(stringResource(R.string.people_confirm_detail))
                    }
                }
                TextButton(
                    onClick = { viewModel.onEditDetail(fact.id) },
                    enabled = !busy,
                    modifier = Modifier.testTag(PeopleTags.editDetail(fact.id)),
                ) {
                    Text(stringResource(R.string.people_edit))
                }
                TextButton(
                    onClick = { viewModel.onDeleteDetail(fact.id) },
                    enabled = !busy,
                    modifier = Modifier.testTag(PeopleTags.deleteDetail(fact.id)),
                ) {
                    Text(stringResource(R.string.people_delete))
                }
            }
        }
    }
}

@Composable
internal fun sourceLabel(provenance: Provenance): String = stringResource(
    when (provenance) {
        Provenance.USER_ENTERED -> R.string.people_source_user
        Provenance.IMPORTED -> R.string.people_source_imported
        Provenance.INFERRED -> R.string.people_source_inferred
    },
)

@Composable
private fun statusLabel(confirmed: Boolean): String =
    stringResource(if (confirmed) R.string.people_status_confirmed else R.string.people_status_unconfirmed)

/** Every kind of detail, except one-only kinds such as the birthday once there is one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddDetailSection(page: PersonPage, busy: Boolean, onAdd: (FactCategory) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.people_add_detail_title))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailCategories.ordered
                .filterNot { category -> category in DetailCategories.single && page.facts.any { it.category == category } }
                .forEach { category ->
                    AssistChip(
                        onClick = { onAdd(category) },
                        enabled = !busy,
                        label = { Text(stringResource(DetailCategories.title(category))) },
                        modifier = Modifier.testTag(PeopleTags.addDetail(category)),
                    )
                }
        }
    }
}

@Composable
private fun SamePersonSection(busy: Boolean, canMerge: Boolean, canSplit: Boolean, viewModel: PeopleViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.people_same_or_two_title))
        Text(text = stringResource(R.string.people_same_or_two_text), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = viewModel::onStartMerge,
            enabled = !busy && canMerge,
            modifier = Modifier.testTag(PeopleTags.MERGE_START),
        ) {
            Text(stringResource(R.string.people_merge_start))
        }
        OutlinedButton(
            onClick = viewModel::onStartSplit,
            enabled = !busy && canSplit,
            modifier = Modifier.testTag(PeopleTags.SPLIT_START),
        ) {
            Text(stringResource(R.string.people_split_start))
        }
    }
}
