package app.parlance.feature.dates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.parlance.core.dates.DateIdea
import app.parlance.core.dates.MatchReason
import app.parlance.core.dates.Reason
import app.parlance.core.dates.Suggestion
import app.parlance.core.dates.dateCatalog
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.designsystem.header.ScreenHeader
import app.parlance.core.model.ConnectionId

/** Entry point for the coordinator. The navigation entry owns the ViewModel across folds. */
@Composable
fun DatesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    start: DatesStart? = null,
    onSuggest: ((idea: String, person: ConnectionId?) -> Unit)? = null,
) {
    val model = hiltViewModel<DatesViewModel>()
    if (start != null) LaunchedEffect(model.people, model.peopleFailed) { model.start(start) }
    DatesContent(onBack, model, modifier, onSuggest = onSuggest?.let { suggest -> { idea -> suggest(idea, model.person?.id) } })
}

@Composable
internal fun DatesContent(
    onBack: () -> Unit,
    model: DatesViewModel,
    modifier: Modifier = Modifier,
    layout: PaneLayout = currentPaneLayout(),
    onSuggest: ((String) -> Unit)? = null,
) {
    val wide = layout == PaneLayout.TWO_PANE
    val plan = model.plan
    val goBack = model.picking || plan != null || (!wide && model.page == DatesPage.IDEAS)
    BackHandler(enabled = goBack) { model.back() }
    val filters = rememberScrollState()
    val results = rememberScrollState()
    LaunchedEffect(model.person, model.list, model.choices) { results.scrollTo(0) }

    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenHeader(
            title = stringResource(if (plan == null) R.string.dates_title else R.string.dates_plan),
            onBack = { if (goBack) model.back() else onBack() },
            backDescription = stringResource(R.string.dates_back),
            actions = {
                if (!wide && model.page == DatesPage.IDEAS) {
                    TextButton(onClick = model::back) { Text(stringResource(R.string.dates_choices)) }
                }
            },
        )
        if (plan != null) {
            AdaptivePanes(
                first = { PlanOverview(model, plan) },
                second = { Checklist(model, plan) },
                modifier = Modifier.fillMaxWidth().weight(1f),
                paneLayout = layout,
                contentPadding = PaddingValues(16.dp),
                spacing = 20.dp,
            )
        } else {
            // Scroll the two panes independently. On the cover keep both positions while swapping.
            Row(Modifier.fillMaxWidth().weight(1f)) {
                if (wide || model.page == DatesPage.CHOOSE) {
                    Column(Modifier.weight(1f).testTag("dates_choices").verticalScroll(filters).padding(16.dp)) {
                        DateChoices(model)
                    }
                }
                if (wide || model.page == DatesPage.IDEAS) {
                    Column(
                        Modifier.weight(1f).testTag("dates_results").verticalScroll(results).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Ideas(model, onSuggest)
                    }
                }
            }
            if (!wide && model.page == DatesPage.CHOOSE) {
                Button(
                    onClick = { model.showIdeas() },
                    enabled = !model.loading,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) { Text(stringResource(R.string.dates_show)) }
            }
        }
    }
}

@Composable
private fun Ideas(model: DatesViewModel, onSuggest: ((String) -> Unit)?) {
    model.person?.let { Text(stringResource(R.string.dates_for, it.label()), style = MaterialTheme.typography.titleMedium) }
    if (model.loading) {
        Hint(stringResource(R.string.dates_loading))
        return
    }
    val marks = model.marks
    val list = model.list
    if (marks == null) {
        Hint(stringResource(if (model.profileFailed) R.string.dates_profile_failed else R.string.dates_lists_failed))
    } else {
        ChoicesRow {
            Choice(stringResource(R.string.dates_ideas), list == null) { model.showIdeas() }
            Choice(stringResource(R.string.dates_saved), list == Mark.SAVED) { model.showIdeas(Mark.SAVED) }
            Choice(stringResource(R.string.dates_done), list == Mark.DONE) { model.showIdeas(Mark.DONE) }
            Choice(stringResource(R.string.dates_dismissed), list == Mark.DISMISSED) { model.showIdeas(Mark.DISMISSED) }
        }
    }
    if (model.markFailed) ErrorText(stringResource(R.string.dates_mark_failed))
    if (list != null) {
        val entries = dateCatalog.filter { marks?.byTitle?.get(it.title) == list }
        if (entries.isEmpty()) Hint(stringResource(R.string.dates_none_here))
        entries.forEachIndexed { index, idea ->
            IdeaCard(model, idea, if (list == Mark.SAVED) model.match(idea) else null, index)
        }
    } else {
        PersonalIdeas(model, onSuggest)
        Hint(stringResource(R.string.dates_local_note))
        when {
            model.ideas.isEmpty() && !model.refreshed -> Hint(stringResource(R.string.dates_empty))
            model.more -> OutlinedButton(onClick = model::refresh) { Text(stringResource(R.string.dates_refresh)) }
            else -> {
                Hint(stringResource(R.string.dates_exhausted))
                if (model.refreshed) {
                    OutlinedButton(onClick = model::refresh) { Text(stringResource(R.string.dates_restart)) }
                }
            }
        }
        model.ideas.forEachIndexed { index, match -> IdeaCard(model, match.idea, match, index) }
    }
}

@Composable
private fun IdeaCard(model: DatesViewModel, idea: DateIdea, match: Suggestion?, index: Int) {
    val mark = model.marks?.byTitle?.get(idea.title)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(idea.title, style = MaterialTheme.typography.titleMedium)
            if (match != null) {
                Summary(match)
                Button(
                    onClick = { model.openPlan(idea) },
                    modifier = Modifier.testTag("dates_plan_$index"),
                ) { Text(stringResource(R.string.dates_plan)) }
            } else if (mark == Mark.SAVED) {
                Hint(stringResource(R.string.dates_mismatch))
            }
            idea.placeSearch()?.let { FindPlacesButton(it, "dates_places_$index") }
            if (model.marks != null) {
                HorizontalDivider()
                val enabled = !model.marking
                ChoicesRow {
                    if (mark == Mark.DONE || mark == Mark.DISMISSED) {
                        TextButton(onClick = { model.mark(idea, null) }, enabled = enabled) {
                            Text(stringResource(R.string.dates_restore))
                        }
                    } else {
                        val saved = mark == Mark.SAVED
                        TextButton(
                            onClick = { model.mark(idea, if (saved) null else Mark.SAVED) },
                            enabled = enabled,
                            modifier = Modifier.testTag("dates_save_$index"),
                        ) { Text(stringResource(if (saved) R.string.dates_unsave else R.string.dates_save)) }
                        TextButton(onClick = { model.mark(idea, Mark.DISMISSED) }, enabled = enabled) {
                            Text(stringResource(R.string.dates_dismiss))
                        }
                        TextButton(onClick = { model.mark(idea, Mark.DONE) }, enabled = enabled) {
                            Text(stringResource(R.string.dates_mark_done))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FindPlacesButton(search: String, tag: String) {
    val context = LocalContext.current
    var failed by remember(search) { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { failed = !context.findPlaces(search) }, modifier = Modifier.testTag(tag)) {
            Text(stringResource(R.string.dates_find_places))
        }
        if (failed) ErrorText(stringResource(R.string.dates_no_maps))
    }
}

@Composable
internal fun Summary(match: Suggestion) {
    val idea = match.idea
    Hint(stringResource(R.string.dates_summary, idea.minutes, stringResource(idea.setting.label()), stringResource(idea.energy.label())))
    val reasons = match.reasons.map { reasonText(it) }
    Text(reasons.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun reasonText(reason: MatchReason): String = when (reason.kind) {
    Reason.FITS_BUDGET -> stringResource(R.string.dates_fits)
    Reason.EASY_TO_TALK -> stringResource(R.string.dates_talk)
    Reason.SHARED_INTEREST -> stringResource(R.string.dates_interest_fit, stringResource(checkNotNull(reason.tag).label()))
    Reason.STAGE_FIT -> stringResource(R.string.dates_stage_fit)
    Reason.GOOD_TIME -> stringResource(R.string.dates_good_time)
    Reason.WEATHER_FIT -> stringResource(R.string.dates_weather_fit)
    Reason.RECENT -> stringResource(R.string.dates_recent)
}

@Composable
internal fun ErrorText(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
