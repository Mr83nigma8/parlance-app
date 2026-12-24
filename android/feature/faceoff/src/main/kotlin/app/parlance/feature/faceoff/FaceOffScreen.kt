package app.parlance.feature.faceoff

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.designsystem.header.ScreenHeader
import java.time.Instant
import java.time.ZoneId

@Composable
fun FaceOffScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    FaceOffContent(hiltViewModel(), onBack, modifier)
}

@Composable
internal fun FaceOffContent(
    model: FaceOffViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    launchPicker: (() -> Unit)? = null,
) {
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(20), model::start)
    val archive = model.archive
    val round = archive?.active
    val result = model.result
    val locked = round?.locked == true
    var returned by remember(round?.id) { mutableStateOf(false) }
    val handBack = round?.friend == true && !locked && !returned
    BackHandler(enabled = locked || handBack || model.busy) { }
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        if (!locked && !handBack && archive != null) {
            ScreenHeader(
                title = stringResource(R.string.faceoff_title),
                onBack = onBack,
                backDescription = stringResource(R.string.faceoff_back),
                backEnabled = !model.busy,
            )
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            model.error?.let {
                Text(stringResource(it), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = model::reload) { Text(stringResource(R.string.faceoff_retry)) }
            }
            when {
                archive == null -> Text(stringResource(R.string.faceoff_opening))
                round == null -> Start(model, archive) {
                    try {
                        if (launchPicker != null) launchPicker() else picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    } catch (_: ActivityNotFoundException) {
                        model.onPickerMissing()
                    } catch (_: SecurityException) {
                        model.onPickerMissing()
                    }
                }
                locked && !model.passed -> {
                    Text(stringResource(R.string.faceoff_pass), Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                    Text(stringResource(R.string.faceoff_explain))
                    Button(onClick = model::pass, enabled = !model.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                        Text(stringResource(R.string.faceoff_start))
                    }
                }
                handBack -> {
                    Text(stringResource(R.string.faceoff_hand_back), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    Button(onClick = { returned = true }) { Text(stringResource(R.string.faceoff_owner)) }
                }
                result != null -> {
                    val match = result.next
                    val pair = model.pair
                    if (match != null && pair != null) {
                        Text(
                            stringResource(R.string.faceoff_pick, stringResource(round.purpose.label())),
                            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                        )
                        Pairs(pair, match, !model.busy) { model.pick(match, it) }
                        OutlinedButton(onClick = { model.pick(match, null) }, enabled = !model.busy) {
                            Text(stringResource(R.string.faceoff_tie))
                        }
                    }
                    if (round.picks.isNotEmpty() && (!round.friend || locked)) {
                        TextButton(onClick = model::undo, enabled = !model.busy) { Text(stringResource(R.string.faceoff_undo)) }
                    }
                    Text(stringResource(R.string.faceoff_remaining, round.remaining))
                    if (!locked) Results(model, round, result)
                }
            }
        }
    }
}

@Composable
private fun Pairs(pair: PairImages, ids: Pair<Int, Int>, enabled: Boolean, onPick: (Int) -> Unit) {
    val wide = currentPaneLayout() == PaneLayout.TWO_PANE
    @Composable fun Photo(number: Int, bitmap: Bitmap, area: Modifier) {
        OutlinedCard(area.clickable(enabled = enabled, role = Role.Button) { onPick(number) }) {
            Image(bitmap.asImageBitmap(), null, Modifier.fillMaxWidth().height(if (wide) 280.dp else 230.dp))
            Text(stringResource(R.string.faceoff_n, number), Modifier.padding(8.dp))
        }
    }
    if (wide) {
        Row(Modifier.fillMaxWidth().testTag("pair_wide"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Photo(ids.first, pair.first, Modifier.weight(1f))
            Photo(ids.second, pair.second, Modifier.weight(1f))
        }
    } else {
        Column(Modifier.testTag("pair_cover"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Photo(ids.first, pair.first, Modifier.fillMaxWidth())
            Photo(ids.second, pair.second, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Results(model: FaceOffViewModel, round: Round, result: Result) {
    var remove by remember { mutableStateOf(false) }
    val label = if (round.remaining == 0) R.string.faceoff_finished else R.string.faceoff_rank
    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    if (result.incomplete) Text(stringResource(R.string.faceoff_none))
    result.ranked.forEachIndexed { index, number ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            val photo by produceState<Bitmap?>(null, round.id, number) {
                value = null
                value = model.thumbnail(round, number)
            }
            // Reserve the row before decode so Finish cannot move under a tap.
            Box(Modifier.size(72.dp)) {
                photo?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
            }
            Text(stringResource(R.string.faceoff_result, index + 1, number), Modifier.padding(8.dp))
        }
    }
    Text(stringResource(R.string.faceoff_deletes))
    Button(onClick = { model.finish(true) }, enabled = !model.busy && round.picks.isNotEmpty()) {
        Text(stringResource(R.string.faceoff_finish))
    }
    OutlinedButton(onClick = { remove = true }, enabled = !model.busy) { Text(stringResource(R.string.faceoff_remove)) }
    if (remove) {
        AlertDialog(
            onDismissRequest = { remove = false },
            title = { Text(stringResource(R.string.faceoff_confirm)) },
            confirmButton = {
                TextButton(onClick = { remove = false; model.finish(false) }) { Text(stringResource(R.string.faceoff_remove)) }
            },
            dismissButton = { TextButton(onClick = { remove = false }) { Text(stringResource(R.string.faceoff_cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Start(model: FaceOffViewModel, archive: Archive, pick: () -> Unit) {
    Text(stringResource(R.string.faceoff_hint))
    Text(stringResource(R.string.faceoff_count))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Purpose.entries.forEach { purpose ->
            FilterChip(model.purpose == purpose, { model.purpose = purpose }, { Text(stringResource(purpose.label())) })
        }
    }
    FilterChip(model.friend, { model.friend = !model.friend }, { Text(stringResource(R.string.faceoff_friend)) })
    if (model.friend) Text(stringResource(R.string.faceoff_explain))
    Text(stringResource(R.string.faceoff_clean))
    Button(onClick = pick, enabled = !model.busy) { Text(stringResource(R.string.faceoff_choose)) }
    if (archive.rankings.isNotEmpty()) Text(stringResource(R.string.faceoff_history), style = MaterialTheme.typography.titleMedium)
    archive.rankings.forEach { ranking ->
        val date = Instant.ofEpochMilli(ranking.at).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        Text(stringResource(R.string.faceoff_date, date, stringResource(ranking.purpose.label()), ranking.decisions))
        if (ranking.order.size < ranking.count) Text(stringResource(R.string.faceoff_none))
        ranking.order.forEachIndexed { index, number -> Text(stringResource(R.string.faceoff_result, index + 1, number)) }
    }
}

private fun Purpose.label() = when (this) {
    Purpose.MAIN -> R.string.faceoff_main
    Purpose.FULL_BODY -> R.string.faceoff_full
    Purpose.EVERYDAY -> R.string.faceoff_everyday
    Purpose.ACTIVITY -> R.string.faceoff_activity
    Purpose.TRAVEL -> R.string.faceoff_travel
    Purpose.SOCIAL -> R.string.faceoff_social
}
