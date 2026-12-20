package app.parlance.feature.connections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.Fact
import app.parlance.core.model.Provenance

/**
 * A step started from [page] that fills the window: linking a handle, choosing whom to merge with,
 * choosing what to split off, or confirming one of these side by side.
 */
@Composable
internal fun PeopleFlowScreen(
    flow: PeopleFlow,
    page: PersonPage,
    viewModel: PeopleViewModel,
    paneLayout: PaneLayout,
    onBack: () -> Unit,
) {
    val title = stringResource(
        when (flow) {
            is PeopleFlow.EditText -> when (val target = flow.target) {
                EditTarget.Name -> R.string.people_edit_name
                is EditTarget.NewDetail -> DetailCategories.title(target.category)
                is EditTarget.Detail -> DetailCategories.title(target.category)
            }
            is PeopleFlow.LinkHandle -> R.string.people_link_title
            is PeopleFlow.ConfirmLink -> R.string.people_confirm_link_title
            is PeopleFlow.ChooseMerge -> R.string.people_merge_title
            is PeopleFlow.ConfirmMerge -> R.string.people_confirm_merge_title
            is PeopleFlow.ChooseSplit -> R.string.people_split_title
            is PeopleFlow.ConfirmSplit -> R.string.people_confirm_split_title
        },
    )
    Column(modifier = Modifier.fillMaxSize().testTag(PeopleTags.FLOW)) {
        TopBar(title = title, onBack = onBack)
        when (flow) {
            is PeopleFlow.EditText -> EditTextStep(edit = flow, busy = viewModel.busy, viewModel = viewModel)
            is PeopleFlow.LinkHandle -> LinkForm(flow = flow, busy = viewModel.busy, paneLayout = paneLayout, viewModel = viewModel)
            is PeopleFlow.ConfirmLink -> ConfirmLink(flow = flow, busy = viewModel.busy, viewModel = viewModel)
            is PeopleFlow.ChooseMerge -> MergeChooser(page = page, viewModel = viewModel)
            is PeopleFlow.ConfirmMerge -> ConfirmMerge(flow = flow, busy = viewModel.busy, viewModel = viewModel)
            is PeopleFlow.ChooseSplit -> SplitChooser(flow = flow, page = page, busy = viewModel.busy, viewModel = viewModel)
            is PeopleFlow.ConfirmSplit -> ConfirmSplit(flow = flow, page = page, busy = viewModel.busy, viewModel = viewModel)
        }
    }
}

/** Typing the person's real name, a new detail, or a change to one. Nothing is saved until Save or Add. */
@Composable
private fun EditTextStep(edit: PeopleFlow.EditText, busy: Boolean, viewModel: PeopleViewModel) {
    val target = edit.target
    val label = stringResource(
        when (target) {
            EditTarget.Name -> R.string.people_real_name_label
            is EditTarget.NewDetail -> DetailCategories.title(target.category)
            is EditTarget.Detail -> DetailCategories.title(target.category)
        },
    )
    val placeholder = (target as? EditTarget.NewDetail)?.let { stringResource(DetailCategories.hint(it.category)) }
    val singleLine = target == EditTarget.Name
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .widthIn(max = MaxContentWidth),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = edit.text,
            onValueChange = viewModel::onEditTextChange,
            label = { Text(label) },
            placeholder = if (placeholder != null) {
                { Text(placeholder) }
            } else {
                null
            },
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            maxLines = if (singleLine) 1 else MAX_DETAIL_LINES,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(
                capitalization = if (singleLine) KeyboardCapitalization.Words else KeyboardCapitalization.Sentences,
            ),
            modifier = Modifier.fillMaxWidth().testTag(PeopleTags.DIALOG_FIELD),
        )
        if (target is EditTarget.Detail && target.provenance != Provenance.USER_ENTERED) {
            Text(text = stringResource(R.string.people_edit_detail_note), style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = viewModel::onSaveEdit,
                enabled = !busy && edit.text.isNotBlank(),
                modifier = Modifier.testTag(PeopleTags.DIALOG_CONFIRM),
            ) {
                Text(stringResource(if (target is EditTarget.NewDetail) R.string.people_add else R.string.people_save))
            }
            OutlinedButton(onClick = viewModel::onCancelFlow, enabled = !busy, modifier = Modifier.testTag(PeopleTags.DIALOG_CANCEL)) {
                Text(stringResource(R.string.people_cancel))
            }
        }
    }
}

/** Which app or site, and the username in it. Nothing is linked until the confirm screen. */
@Composable
private fun ColumnScope.LinkForm(flow: PeopleFlow.LinkHandle, busy: Boolean, paneLayout: PaneLayout, viewModel: PeopleViewModel) {
    AdaptivePanes(
        paneLayout = paneLayout,
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(16.dp),
        spacing = 16.dp,
        first = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle(stringResource(R.string.people_link_which_app))
                PlatformPicker(
                    choice = flow.platform,
                    enabled = !busy,
                    onListed = viewModel::onLinkChannel,
                    onOther = viewModel::onLinkOtherPlatform,
                    onOtherName = viewModel::onLinkOtherPlatformName,
                )
            }
        },
        second = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = flow.handle,
                    onValueChange = viewModel::onLinkHandleChange,
                    label = { Text(stringResource(R.string.people_link_handle_label)) },
                    singleLine = true,
                    enabled = !busy,
                    isError = flow.error != null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().testTag(PeopleTags.HANDLE_FIELD),
                )
                Text(text = stringResource(R.string.people_link_handle_hint), style = MaterialTheme.typography.bodySmall)
                flow.error?.let { error ->
                    Text(
                        text = stringResource(error.text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag(PeopleTags.LINK_ERROR),
                    )
                }
                Button(
                    onClick = viewModel::onProposeLink,
                    enabled = !busy && flow.platform.channel != null && flow.handle.isNotBlank(),
                    modifier = Modifier.testTag(PeopleTags.NEXT),
                ) {
                    Text(stringResource(R.string.people_next))
                }
            }
        },
    )
}

/** Everyone else, to choose the entry that is the same person. */
@Composable
private fun MergeChooser(page: PersonPage, viewModel: PeopleViewModel) {
    val others = (viewModel.list as? ListState.Ready)?.people.orEmpty().filter { it.id != page.id }
    val now = System.currentTimeMillis()
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(
                if (others.isEmpty()) R.string.people_merge_nobody else R.string.people_merge_choose_text,
                page.name,
            ),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(16.dp).widthIn(max = MaxContentWidth),
        )
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            items(others, key = { it.id.value }) { row ->
                PersonRowItem(
                    row = row,
                    selected = false,
                    enabled = !viewModel.busy,
                    now = now,
                    tag = PeopleTags.mergeCandidate(row.id),
                    onClick = { viewModel.onChooseMergePartner(row.id) },
                )
            }
        }
    }
}

/** What moves to the other person, and their name. */
@Composable
private fun SplitChooser(flow: PeopleFlow.ChooseSplit, page: PersonPage, busy: Boolean, viewModel: PeopleViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .widthIn(max = MaxContentWidth),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = stringResource(R.string.people_split_text, page.name), style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            value = flow.newName,
            onValueChange = viewModel::onSplitNameChange,
            label = { Text(stringResource(R.string.people_split_name_label)) },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth().testTag(PeopleTags.SPLIT_NAME),
        )
        if (page.facts.isEmpty() && page.links.isEmpty()) {
            Text(text = stringResource(R.string.people_split_nothing), style = MaterialTheme.typography.bodyMedium)
        }
        page.links.forEach { link ->
            CheckRow(
                text = linkLine(link),
                checked = link.id in flow.links,
                enabled = !busy,
                tag = PeopleTags.splitLink(link.id),
                onToggle = { viewModel.onToggleSplitLink(link.id) },
            )
        }
        DetailCategories.ordered.forEach { category ->
            page.facts.filter { it.category == category }.forEach { fact ->
                CheckRow(
                    text = factLine(fact),
                    checked = fact.id in flow.facts,
                    enabled = !busy,
                    tag = PeopleTags.splitFact(fact.id),
                    onToggle = { viewModel.onToggleSplitFact(fact.id) },
                )
            }
        }
        Button(
            onClick = viewModel::onProposeSplit,
            enabled = !busy && flow.newName.isNotBlank() && (flow.facts.isNotEmpty() || flow.links.isNotEmpty()),
            modifier = Modifier.testTag(PeopleTags.NEXT),
        ) {
            Text(stringResource(R.string.people_next))
        }
    }
}

@Composable
private fun CheckRow(text: String, checked: Boolean, enabled: Boolean, tag: String, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ConfirmLink(flow: PeopleFlow.ConfirmLink, busy: Boolean, viewModel: PeopleViewModel) {
    val proposal = flow.proposal
    val platform = platformName(proposal.channel)
    ConfirmLayout(
        explanation = stringResource(R.string.people_confirm_link_text, platform, proposal.handle, flow.person.name),
        start = { PersonCard(label = stringResource(R.string.people_card_person), person = flow.person) },
        end = {
            CardLabel(stringResource(R.string.people_card_handle))
            Text(text = proposal.handle, style = MaterialTheme.typography.titleMedium)
            Text(text = platform, style = MaterialTheme.typography.bodyMedium)
        },
        confirmLabel = stringResource(R.string.people_confirm_link),
        busy = busy,
        onConfirm = viewModel::onConfirmFlow,
        onCancel = viewModel::onCancelFlow,
    )
}

@Composable
private fun ConfirmMerge(flow: PeopleFlow.ConfirmMerge, busy: Boolean, viewModel: PeopleViewModel) {
    ConfirmLayout(
        explanation = stringResource(R.string.people_confirm_merge_text, flow.remove.name, flow.keep.name),
        start = { PersonCard(label = stringResource(R.string.people_card_keep), person = flow.keep) },
        end = { PersonCard(label = stringResource(R.string.people_card_remove), person = flow.remove) },
        confirmLabel = stringResource(R.string.people_confirm_merge),
        busy = busy,
        onConfirm = viewModel::onConfirmFlow,
        onCancel = viewModel::onCancelFlow,
        extra = {
            TextButton(onClick = viewModel::onSwapMerge, enabled = !busy, modifier = Modifier.testTag(PeopleTags.SWAP)) {
                Text(stringResource(R.string.people_merge_swap, flow.remove.name))
            }
        },
    )
}

@Composable
private fun ConfirmSplit(flow: PeopleFlow.ConfirmSplit, page: PersonPage, busy: Boolean, viewModel: PeopleViewModel) {
    val proposal = flow.proposal
    val movingLinks = page.links.filter { it.id in proposal.linkIds }
    val stayingLinks = page.links.filterNot { it.id in proposal.linkIds }
    val movingFacts = page.facts.filter { it.id in proposal.factIds }
    val stayingFacts = page.facts.filterNot { it.id in proposal.factIds }
    ConfirmLayout(
        explanation = stringResource(R.string.people_confirm_split_text, proposal.newDisplayName),
        start = {
            CardLabel(stringResource(R.string.people_card_stays, page.name))
            ItemLines(links = stayingLinks, facts = stayingFacts)
        },
        end = {
            CardLabel(stringResource(R.string.people_card_moves, proposal.newDisplayName))
            ItemLines(links = movingLinks, facts = movingFacts)
        },
        confirmLabel = stringResource(R.string.people_confirm_split),
        busy = busy,
        onConfirm = viewModel::onConfirmFlow,
        onCancel = viewModel::onCancelFlow,
    )
}

/**
 * A confirm screen: what will happen, both sides next to each other (on the cover screen too), and
 * the buttons. Nothing changes unless the owner taps [confirmLabel].
 */
@Composable
private fun ConfirmLayout(
    explanation: String,
    start: @Composable ColumnScope.() -> Unit,
    end: @Composable ColumnScope.() -> Unit,
    confirmLabel: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text = explanation, style = MaterialTheme.typography.bodyLarge)
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag(PeopleTags.SIDE_BY_SIDE),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedCard(modifier = Modifier.weight(1f).fillMaxHeight().testTag(PeopleTags.CONFIRM_START)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = start)
            }
            OutlinedCard(modifier = Modifier.weight(1f).fillMaxHeight().testTag(PeopleTags.CONFIRM_END)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = end)
            }
        }
        Button(onClick = onConfirm, enabled = !busy, modifier = Modifier.testTag(PeopleTags.CONFIRM)) {
            Text(confirmLabel)
        }
        extra?.invoke()
        OutlinedButton(onClick = onCancel, enabled = !busy, modifier = Modifier.testTag(PeopleTags.CANCEL)) {
            Text(stringResource(R.string.people_cancel))
        }
    }
}

@Composable
private fun CardLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
}

/** One person as a confirm screen shows them: name, confirmed nicknames, handles and how much is stored. */
@Composable
private fun PersonCard(label: String, person: PersonSummary) {
    CardLabel(label)
    Text(text = person.name, style = MaterialTheme.typography.titleMedium)
    person.nicknames.forEach { nickname ->
        Text(text = stringResource(R.string.people_quoted, nickname), style = MaterialTheme.typography.bodyMedium)
    }
    if (person.links.isEmpty()) {
        Text(text = stringResource(R.string.people_no_handles), style = MaterialTheme.typography.bodySmall)
    }
    person.links.forEach { link -> Text(text = linkLine(link), style = MaterialTheme.typography.bodySmall) }
    Text(
        text = pluralStringResource(R.plurals.people_details_count, person.detailCount, person.detailCount),
        style = MaterialTheme.typography.bodySmall,
    )
    if (person.conversationCount > 0) {
        Text(
            text = pluralStringResource(R.plurals.people_conversations_count, person.conversationCount, person.conversationCount),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ItemLines(links: List<ChannelLink>, facts: List<Fact>) {
    if (links.isEmpty() && facts.isEmpty()) {
        Text(text = stringResource(R.string.people_card_nothing), style = MaterialTheme.typography.bodyMedium)
    }
    links.forEach { link -> Text(text = linkLine(link), style = MaterialTheme.typography.bodyMedium) }
    facts.forEach { fact -> Text(text = factLine(fact), style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun linkLine(link: ChannelLink): String = stringResource(R.string.people_link_line, platformName(link.channel), link.handle)

@Composable
private fun factLine(fact: Fact): String =
    stringResource(R.string.people_detail_line, stringResource(DetailCategories.title(fact.category)), fact.text)

private const val MAX_DETAIL_LINES = 8
