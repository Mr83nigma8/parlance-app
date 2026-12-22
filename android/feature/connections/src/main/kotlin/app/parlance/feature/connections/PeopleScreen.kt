package app.parlance.feature.connections

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import java.time.Instant

/** Test tags for the People screens. Tags carry IDs at most, never anything about a person. */
internal object PeopleTags {
    const val BACK = "people_back"
    const val LIST_PANE = "people_list_pane"
    const val DETAIL_PANE = "people_detail_pane"
    const val SEARCH = "people_search"
    const val ADD_PERSON = "people_add_person"
    const val EMPTY = "people_empty"
    const val NO_MATCH = "people_no_match"
    const val PLACEHOLDER = "people_placeholder"
    const val LOADING = "people_loading"
    const val PROBLEM = "people_problem"
    const val NOTICE = "people_notice"
    /** Opens the screen recording screen for the open person (issue #118). */
    const val ADD_RECORDING = "people_add_recording"

    const val PERSON_PAGE = "people_person_page"
    const val PERSON_NAME = "people_person_name"
    const val EDIT_NAME = "people_edit_name"
    const val LINK_START = "people_link_start"
    const val MERGE_START = "people_merge_start"
    const val SPLIT_START = "people_split_start"
    const val DELETE_PERSON = "people_delete_person"
    const val DIALOG_FIELD = "people_dialog_field"
    const val DIALOG_CONFIRM = "people_dialog_confirm"
    const val DIALOG_CANCEL = "people_dialog_cancel"
    const val FLOW = "people_flow"
    const val HANDLE_FIELD = "people_handle_field"
    const val LINK_ERROR = "people_link_error"
    const val NEXT = "people_next"
    const val SPLIT_NAME = "people_split_name"
    const val SIDE_BY_SIDE = "people_side_by_side"
    const val CONFIRM_START = "people_confirm_start"
    const val CONFIRM_END = "people_confirm_end"
    const val CONFIRM = "people_confirm"
    const val CANCEL = "people_cancel"
    const val SWAP = "people_swap"
    const val ADD_SCREEN = "people_add_screen"
    const val ADD_NAME = "people_add_name"
    const val ADD_HANDLE = "people_add_handle"
    const val ADD_CONFIRM = "people_add_confirm"
    const val PLATFORM_OTHER = "people_platform_other"
    const val OTHER_PLATFORM_FIELD = "people_other_platform_field"

    fun row(id: ConnectionId) = "people_row_${id.value}"
    fun mergeCandidate(id: ConnectionId) = "people_merge_candidate_${id.value}"
    fun detail(id: FactId) = "people_detail_${id.value}"
    fun confirmDetail(id: FactId) = "people_confirm_detail_${id.value}"
    fun editDetail(id: FactId) = "people_edit_detail_${id.value}"
    fun deleteDetail(id: FactId) = "people_delete_detail_${id.value}"
    fun unlink(id: ChannelLinkId) = "people_unlink_${id.value}"
    fun addDetail(category: FactCategory) = "people_add_${category.key}"
    fun section(category: FactCategory) = "people_section_${category.key}"
    fun platform(key: String) = "people_platform_$key"
    fun splitFact(id: FactId) = "people_split_fact_${id.value}"
    fun splitLink(id: ChannelLinkId) = "people_split_link_${id.value}"
}

/**
 * X Vault's People screens (issue #56): everyone the owner keeps details about, and a page for
 * each person. On wide windows, such as the Galaxy Z Fold8's inner screen, the list and the open
 * page show side by side; on the cover screen they show one at a time, and Back returns from the
 * page to the list. Folding or unfolding keeps the open person, the search and anything typed.
 *
 * @param onBack leaves People.
 * @param onAddRecording opens the screen recording screen for one person (issue #118).
 */
@Composable
fun PeopleScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAddRecording: ((ConnectionId) -> Unit)? = null,
    viewModel: PeopleViewModel = hiltViewModel(),
) {
    PeopleScreen(
        viewModel = viewModel,
        onBack = onBack,
        paneLayout = currentPaneLayout(),
        modifier = modifier,
        onAddRecording = onAddRecording,
    )
}

/** The People screens for [paneLayout]; tests pass the layout to fold and unfold. */
@Composable
internal fun PeopleScreen(
    viewModel: PeopleViewModel,
    onBack: () -> Unit,
    paneLayout: PaneLayout,
    modifier: Modifier = Modifier,
    onAddRecording: ((ConnectionId) -> Unit)? = null,
) {
    // Back from the recording screen, which may have added details: show them.
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed()
        onPauseOrDispose {}
    }
    val addRecording: ((ConnectionId) -> Unit)? = onAddRecording?.let { open ->
        { id ->
            viewModel.onLeavingToRecord()
            open(id)
        }
    }
    val twoPanes = paneLayout == PaneLayout.TWO_PANE
    BackHandler(enabled = viewModel.handlesBack(twoPanes)) { viewModel.onBack(twoPanes) }
    val goBack = { if (!viewModel.onBack(twoPanes)) onBack() }
    // Kept here, outside the panes, so the list and the page keep their places when the layout
    // changes or a step covers them.
    val listState = rememberLazyListState()
    val selectedId = viewModel.selectedId
    val pageScroll = remember(selectedId) { ScrollState(0) }
    // Only the open person's page, and only once it has loaded for that person.
    val openPage = (viewModel.page as? PageState.Ready)?.page?.takeIf { it.id == selectedId }
    val flow = viewModel.flow?.takeIf { it.personId == selectedId }

    val adding = viewModel.adding

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        if (adding != null) {
            val sameName = adding.name.isNotBlank() &&
                (viewModel.list as? ListState.Ready)?.people.orEmpty()
                    .any { PeopleSearch.fold(it.name) == PeopleSearch.fold(adding.name) }
            AddPersonScreen(
                form = adding,
                busy = viewModel.busy,
                sameName = sameName,
                paneLayout = paneLayout,
                viewModel = viewModel,
                onBack = goBack,
            )
        } else if (flow != null && openPage != null) {
            PeopleFlowScreen(flow = flow, page = openPage, viewModel = viewModel, paneLayout = paneLayout, onBack = goBack)
        } else {
            TopBar(title = stringResource(R.string.people_title), onBack = goBack)
            viewModel.notice?.let { notice -> NoticeBanner(notice, viewModel::onDismissNotice) }
            ListAndDetail(
                viewModel = viewModel,
                twoPanes = twoPanes,
                listState = listState,
                pageScroll = pageScroll,
                openPage = openPage,
                onAddRecording = addRecording,
            )
        }
    }
    PeopleDialogs(viewModel = viewModel, openPage = openPage)
}

@Composable
private fun ListAndDetail(
    viewModel: PeopleViewModel,
    twoPanes: Boolean,
    listState: LazyListState,
    pageScroll: ScrollState,
    openPage: PersonPage?,
    onAddRecording: ((ConnectionId) -> Unit)?,
) {
    val selectedId = viewModel.selectedId
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val listWidth = (maxWidth * LIST_SHARE).coerceIn(MIN_LIST_WIDTH, MAX_LIST_WIDTH)
        Row(modifier = Modifier.fillMaxSize()) {
            // Each pane keeps its place in the composition whether or not the other one shows.
            if (twoPanes || selectedId == null) {
                Box(modifier = if (twoPanes) Modifier.width(listWidth).fillMaxHeight() else Modifier.fillMaxSize()) {
                    PeopleListPane(viewModel = viewModel, twoPanes = twoPanes, listState = listState)
                }
            }
            if (twoPanes) VerticalDivider()
            if (twoPanes || selectedId != null) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight().testTag(PeopleTags.DETAIL_PANE)) {
                    DetailPane(viewModel = viewModel, openPage = openPage, pageScroll = pageScroll, onAddRecording = onAddRecording)
                }
            }
        }
    }
}

@Composable
private fun PeopleListPane(viewModel: PeopleViewModel, twoPanes: Boolean, listState: LazyListState) {
    Column(modifier = Modifier.fillMaxSize().testTag(PeopleTags.LIST_PANE)) {
        when (val list = viewModel.list) {
            ListState.Loading -> LoadingBox()
            is ListState.Problem -> ProblemBox(list.problem, viewModel::onRetry)
            is ListState.Ready -> if (list.people.isEmpty()) {
                EmptyVault(busy = viewModel.busy, onAddPerson = viewModel::onAddPerson)
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchField(query = viewModel.query, onQueryChange = viewModel::onQueryChange)
                    AddPersonButton(busy = viewModel.busy, onClick = viewModel::onAddPerson)
                }
                val people = viewModel.visiblePeople
                if (people.isEmpty()) {
                    Text(
                        text = stringResource(R.string.people_no_match),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp).testTag(PeopleTags.NO_MATCH),
                    )
                } else {
                    val now = System.currentTimeMillis()
                    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
                        // Keyed by ID: Android may save these keys, and an ID says nothing about anyone.
                        items(people, key = { it.id.value }) { row ->
                            PersonRowItem(
                                row = row,
                                selected = twoPanes && row.id == viewModel.selectedId,
                                enabled = !viewModel.busy,
                                now = now,
                                tag = PeopleTags.row(row.id),
                                onClick = { viewModel.onSelect(row.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        label = { Text(stringResource(R.string.people_search_label)) },
        leadingIcon = { Icon(painterResource(R.drawable.people_ic_search), contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search,
        ),
        modifier = Modifier.fillMaxWidth().testTag(PeopleTags.SEARCH),
    )
}

@Composable
private fun AddPersonButton(busy: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = !busy, modifier = Modifier.testTag(PeopleTags.ADD_PERSON)) {
        Text(stringResource(R.string.people_add_person))
    }
}

/** One person in a list: their name with each username and app, confirmed nicknames, and when they last changed. */
@Composable
internal fun PersonRowItem(
    row: PersonRow,
    selected: Boolean,
    enabled: Boolean,
    now: Long,
    tag: String,
    onClick: () -> Unit,
) {
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, onClick = onClick)
            .background(background)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = personLabel(row.name, row.links),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        val nicknames = row.nicknames.map { stringResource(R.string.people_quoted, it) }.joinToString(", ")
        if (nicknames.isNotEmpty()) {
            Text(
                text = nicknames,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = stringResource(R.string.people_updated, relativeTime(row.updatedAt, now)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** No one yet: what X Vault is for, and Add person. */
@Composable
private fun EmptyVault(busy: Boolean, onAddPerson: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .widthIn(max = MaxContentWidth)
            .testTag(PeopleTags.EMPTY),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.people_empty_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(text = stringResource(R.string.people_empty_text), style = MaterialTheme.typography.bodyLarge)
        AddPersonButton(busy = busy, onClick = onAddPerson)
    }
}

@Composable
private fun DetailPane(
    viewModel: PeopleViewModel,
    openPage: PersonPage?,
    pageScroll: ScrollState,
    onAddRecording: ((ConnectionId) -> Unit)?,
) {
    val selectedId = viewModel.selectedId
    val page = viewModel.page
    when {
        selectedId == null -> Text(
            text = stringResource(R.string.people_choose_someone),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp).testTag(PeopleTags.PLACEHOLDER),
        )
        openPage != null -> PersonPagePane(
            page = openPage,
            busy = viewModel.busy,
            canMerge = viewModel.peopleCount > 1,
            scrollState = pageScroll,
            viewModel = viewModel,
            onAddRecording = onAddRecording,
        )
        page is PageState.Problem && page.id == selectedId -> ProblemBox(page.problem, viewModel::onRetry)
        else -> LoadingBox()
    }
}

@Composable
internal fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag(PeopleTags.BACK)) {
            Icon(painter = painterResource(R.drawable.people_ic_back), contentDescription = stringResource(R.string.people_back))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
    }
}

@Composable
private fun NoticeBanner(notice: Notice, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(PeopleTags.NOTICE),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = stringResource(notice.text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.people_dismiss)) }
        }
    }
}

@Composable
internal fun LoadingBox() {
    val description = stringResource(R.string.people_loading)
    Box(modifier = Modifier.fillMaxSize().testTag(PeopleTags.LOADING), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = description })
    }
}

@Composable
private fun ProblemBox(problem: VaultProblem, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp).testTag(PeopleTags.PROBLEM),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = stringResource(problem.text), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onRetry) { Text(stringResource(R.string.people_try_again)) }
    }
}

/**
 * A person's name with each confirmed username and its app, such as "Ysolde Marrowick
 * (starlit.quokka · Lanternly)". A username that is the name itself (someone added by username
 * only) shows its app alone: "starlit.quokka (Lanternly)".
 */
@Composable
internal fun personLabel(name: String, links: List<ChannelLink>): String {
    if (links.isEmpty()) return name
    val nameKey = PeopleSearch.fold(name).removePrefix("@")
    val parts = links.map { link ->
        val platform = platformName(link.channel)
        if (PeopleSearch.fold(link.handle).removePrefix("@") == nameKey) {
            platform
        } else {
            stringResource(R.string.people_link_line, platform, link.handle)
        }
    }
    return stringResource(R.string.people_name_with_links, name, parts.joinToString(", "))
}

/** "Updated 5 min. ago", "Updated yesterday", "Updated Dec 3": in the phone's language and time zone. */
internal fun relativeTime(time: Instant, now: Long): String {
    val millis = time.toEpochMilli().coerceAtMost(now)
    return DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
}

/** The list's share of a two-pane window, and its narrowest and widest. */
private const val LIST_SHARE = 0.4f
private val MIN_LIST_WIDTH = 280.dp
private val MAX_LIST_WIDTH = 400.dp
