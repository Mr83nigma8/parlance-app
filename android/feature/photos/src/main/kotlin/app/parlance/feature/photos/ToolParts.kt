package app.parlance.feature.photos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.lineup.SlotReason
import app.parlance.core.ratings.PhotoConsensus
import app.parlance.core.ratings.RatingCriterion

/** Cards with a photo and text beside it: one column on the cover screen, two from 600 dp or so. */
private val CARD_WIDTH = 280.dp

private fun LazyGridScope.intro(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        Column(modifier = Modifier.widthIn(max = MaxContentWidth), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Small(text: String) =
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** What the phone found about a photo. The words are about the picture, never about him. */
@Composable
internal fun CheckSummary(check: PhotoCheck, nearCopy: Boolean, face: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = stringResource(R.string.photos_quality, check.score), style = MaterialTheme.typography.titleSmall)
        Text(
            text = if (check.reasons.isEmpty()) {
                stringResource(R.string.photos_quality_good)
            } else {
                stringResource(R.string.photos_quality_reasons, check.reasons.joinToString())
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (face) Text(text = stringResource(R.string.photos_face), style = MaterialTheme.typography.bodyMedium)
        if (nearCopy) Text(text = stringResource(R.string.photos_near_copy), style = MaterialTheme.typography.bodyMedium)
    }
}

// Checking on the phone

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckPart(viewModel: PhotosViewModel, grid: LazyGridState, onScan: () -> Unit, onChoose: () -> Unit) {
    val candidates = viewModel.candidates
    val data = viewModel.data
    val library = data.library
    val ids = library.ids
    val spares = remember(data) { nearCopies(ids.mapNotNull { id -> data.checks[id]?.let { id to it } }).spares() }
    // Only the ones with something to say.
    val couldBeBetter = ids.filter { id -> id in spares || data.checks[id]?.reasons?.isNotEmpty() == true }
    PhotoGrid(minCell = CARD_WIDTH, state = grid, modifier = Modifier.fillMaxSize()) {
        intro {
            Text(
                text = stringResource(R.string.photos_check_intro, PhotosViewModel.MOST_TO_CHECK),
                style = MaterialTheme.typography.bodyLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onScan, enabled = viewModel.work == null, modifier = Modifier.testTag(PhotosTags.SCAN)) {
                    Text(stringResource(R.string.photos_scan))
                }
                OutlinedButton(onClick = onChoose, enabled = viewModel.work == null, modifier = Modifier.testTag(PhotosTags.CHOOSE_TO_CHECK)) {
                    Text(stringResource(R.string.photos_choose_to_check))
                }
                if (candidates.isNotEmpty()) {
                    CategoryMenu(
                        label = pluralStringResource(R.plurals.photos_add_chosen, viewModel.chosen.size, viewModel.chosen.size),
                        categories = library.categories,
                        offered = library.categories.indices.toList(),
                        tag = PhotosTags.ADD_CHOSEN,
                        enabled = viewModel.chosen.isNotEmpty() && viewModel.work == null,
                        onChoose = viewModel::onAddChosen,
                    )
                    TextButton(
                        onClick = viewModel::onForgetCandidates,
                        enabled = viewModel.work == null,
                        modifier = Modifier.testTag(PhotosTags.FORGET_CHECKED),
                    ) {
                        Text(stringResource(R.string.photos_forget_checked))
                    }
                }
            }
            Small(stringResource(R.string.photos_check_privacy))
            if (candidates.isNotEmpty()) {
                Text(text = stringResource(R.string.photos_shortlist), style = MaterialTheme.typography.titleMedium)
            } else if (ids.isNotEmpty()) {
                Text(
                    text = stringResource(if (couldBeBetter.isEmpty()) R.string.photos_library_good else R.string.photos_library_could_be_better),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        if (candidates.isNotEmpty()) {
            itemsIndexed(candidates) { index, candidate ->
                TickCard(
                    ticked = candidate.photo in viewModel.chosen,
                    onTick = { viewModel.onChoose(candidate.photo) },
                    modifier = Modifier.testTag(PhotosTags.candidate(index)),
                    picture = { Picture(candidate.thumbnail, null, ContentScale.Crop, Modifier.size(96.dp)) },
                ) { CheckSummary(candidate.check, candidate.nearCopy, candidate.face) }
            }
        } else {
            itemsIndexed(couldBeBetter, key = { _, id -> id }) { _, id ->
                PhotoCard(picture = { SavedThumbnail(id, viewModel, null, Modifier.size(96.dp)) }) {
                    data.checks[id]?.let { CheckSummary(it, nearCopy = id in spares) }
                }
            }
        }
    }
}

@Composable
private fun PhotoCard(modifier: Modifier = Modifier, picture: @Composable () -> Unit, content: @Composable () -> Unit) {
    OutlinedCard(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            picture()
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        }
    }
}

/** The whole card is the checkbox. */
@Composable
private fun TickCard(
    ticked: Boolean,
    onTick: () -> Unit,
    modifier: Modifier = Modifier,
    picture: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    PhotoCard(
        modifier = modifier.toggleable(value = ticked, role = Role.Checkbox, onValueChange = { onTick() }),
        picture = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                picture()
                Checkbox(checked = ticked, onCheckedChange = null, modifier = Modifier.padding(8.dp))
            }
        },
        content = content,
    )
}

// Ratings

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RatingsPart(viewModel: PhotosViewModel, grid: LazyGridState) {
    val data = viewModel.data
    val ratings = remember(data) { data.consensus() }
    // Best-rated first, then the ones without a rating.
    val ids = remember(data) { data.library.ids.sortedByDescending { ratings[it]?.overallScore ?: 0.0 } }
    PhotoGrid(minCell = CARD_WIDTH, state = grid, modifier = Modifier.fillMaxSize()) {
        intro {
            Text(text = stringResource(R.string.photos_ratings_intro), style = MaterialTheme.typography.bodyLarge)
            if (ids.isEmpty()) {
                Text(text = stringResource(R.string.photos_empty), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(text = stringResource(R.string.photos_ratings_privacy), style = MaterialTheme.typography.bodyMedium)
                val requests = viewModel.rateRequests
                Text(
                    text = if (requests == 0) {
                        stringResource(R.string.photos_tick_to_rate)
                    } else {
                        pluralStringResource(R.plurals.photos_requests, requests, requests, viewModel.requestsLeft)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ticked = viewModel.toRate.size
                    Button(
                        onClick = viewModel::onRate,
                        enabled = ticked > 0 && viewModel.work == null,
                        modifier = Modifier.testTag(PhotosTags.RATE),
                    ) {
                        Text(pluralStringResource(R.plurals.photos_rate, ticked, ticked))
                    }
                    OutlinedButton(onClick = viewModel::onTickUnrated, modifier = Modifier.testTag(PhotosTags.TICK_UNRATED)) {
                        Text(stringResource(R.string.photos_tick_unrated))
                    }
                }
            }
        }
        itemsIndexed(ids, key = { _, id -> id }) { index, id ->
            TickCard(
                ticked = id in viewModel.toRate,
                onTick = { viewModel.onTickToRate(id) },
                modifier = Modifier.testTag(PhotosTags.rate(index)),
                picture = { SavedThumbnail(id, viewModel, null, Modifier.size(96.dp)) },
            ) { RatingSummary(ratings[id]) }
        }
    }
}

@Composable
private fun RatingSummary(rating: PhotoConsensus?) {
    val overall = rating?.overallScore
    if (rating == null || overall == null) {
        Text(text = stringResource(R.string.photos_unrated), style = MaterialTheme.typography.bodyMedium)
        return
    }
    Text(text = stringResource(R.string.photos_overall, overall), style = MaterialTheme.typography.titleSmall)
    rating.criteria.values.forEach { result ->
        Small(stringResource(R.string.photos_criterion, stringResource(result.criterion.label()), result.median))
    }
    rating.feedback.forEach { Text(text = it.message, style = MaterialTheme.typography.bodyMedium) }
}

private fun RatingCriterion.label(): Int = when (this) {
    RatingCriterion.CLEAR_FACE -> R.string.photos_criterion_face
    RatingCriterion.LIGHTING -> R.string.photos_criterion_lighting
    RatingCriterion.COMPOSITION -> R.string.photos_criterion_composition
    RatingCriterion.AUTHENTICITY -> R.string.photos_criterion_authenticity
    RatingCriterion.FITS_CATEGORY -> R.string.photos_criterion_category
}

// The lineup

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LineupPart(viewModel: PhotosViewModel, grid: LazyGridState) {
    val data = viewModel.data
    val choosing = viewModel.choosingSlot
    if (choosing != null) {
        ChooseForSlot(viewModel, choosing)
        return
    }
    val lineup = remember(data) { viewModel.lineup() }
    PhotoGrid(minCell = CARD_WIDTH, state = grid, modifier = Modifier.fillMaxSize()) {
        intro {
            Text(text = stringResource(R.string.photos_lineup_intro), style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (count in listOf(PhotosData.FEWER_SLOTS, PhotosData.MORE_SLOTS)) {
                    FilterChip(
                        selected = data.slots == count,
                        onClick = { viewModel.onSlots(count) },
                        label = { Text(stringResource(R.string.photos_slots, count)) },
                        modifier = Modifier.testTag(PhotosTags.slots(count)),
                    )
                }
                Button(
                    onClick = viewModel::onSaveLineup,
                    enabled = lineup.slots.isNotEmpty() && viewModel.work == null,
                    modifier = Modifier.testTag(PhotosTags.SAVE_LINEUP),
                ) {
                    Text(stringResource(R.string.photos_save_lineup))
                }
            }
            Small(stringResource(R.string.photos_save_lineup_note))
            if (lineup.slots.isEmpty()) {
                Text(text = stringResource(R.string.photos_empty), style = MaterialTheme.typography.bodyMedium)
            } else if (lineup.gaps.isNotEmpty()) {
                Text(text = stringResource(R.string.photos_missing), style = MaterialTheme.typography.titleMedium)
                lineup.gaps.forEach { Text(text = stringResource(it.advice()), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        itemsIndexed(lineup.slots, key = { _, slot -> slot.photoId }) { _, slot ->
            val number = slot.slotIndex
            val pinned = slot.reason == SlotReason.PINNED_BY_OWNER
            PhotoCard(
                modifier = Modifier.testTag(PhotosTags.slot(number)),
                picture = { SavedThumbnail(slot.photoId, viewModel, null, Modifier.size(96.dp)) },
            ) {
                Text(
                    text = if (number == 0) stringResource(R.string.photos_slot_main) else stringResource(R.string.photos_slot, number + 1),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (pinned && number == 0) stringResource(R.string.photos_your_main) else slot.explanation,
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { if (pinned) viewModel.onUnpin(number) else viewModel.onPin(number, slot.photoId) },
                        modifier = Modifier.testTag(PhotosTags.pin(number)),
                    ) {
                        Text(stringResource(if (pinned) R.string.photos_unpin else R.string.photos_pin))
                    }
                    TextButton(onClick = { viewModel.onChooseForSlot(number) }, modifier = Modifier.testTag(PhotosTags.change(number))) {
                        Text(stringResource(R.string.photos_change))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChooseForSlot(viewModel: PhotosViewModel, slot: Int) {
    val ids = viewModel.data.library.ids
    PhotoGrid(minCell = 104.dp, state = rememberLazyGridState(), modifier = Modifier.fillMaxSize()) {
        intro {
            Text(text = stringResource(R.string.photos_choose_for_slot, slot + 1), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { viewModel.onChooseForSlot(null) }) { Text(stringResource(R.string.photos_cancel)) }
        }
        itemsIndexed(ids, key = { _, id -> id }) { index, id ->
            SavedThumbnail(
                id = id,
                viewModel = viewModel,
                description = stringResource(R.string.photos_choice, index + 1),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clickable { viewModel.onPin(slot, id) }
                    .testTag(PhotosTags.choice(index)),
            )
        }
    }
}

private fun LineupGap.advice(): Int = when (this) {
    LineupGap.NO_CLEAR_MAIN -> R.string.photos_gap_main
    LineupGap.MAIN_NOT_RATED -> R.string.photos_gap_rate_main
    LineupGap.FULL_BODY -> R.string.photos_gap_full_body
    LineupGap.LIFESTYLE -> R.string.photos_gap_lifestyle
    LineupGap.EVERYDAY -> R.string.photos_gap_everyday
    LineupGap.SOCIAL -> R.string.photos_gap_social
}
