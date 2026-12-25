package app.parlance.feature.studio

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.studio.*

/** @param photoId a photo in Photos to open at once, or null to choose one from the phone. */
@Composable
fun StudioScreen(onBack: () -> Unit, modifier: Modifier = Modifier, photoId: String? = null) {
    val model = hiltViewModel<StudioViewModel>()
    LaunchedEffect(photoId) { photoId?.let { model.openFromPhotos(it) } }
    StudioContent(model, onBack, modifier)
}

@Composable
internal fun StudioContent(
    model: StudioViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    launchPicker: (() -> Unit)? = null,
) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(model::open) }
    val editor = model.editor
    val open = {
        try {
            if (launchPicker != null) launchPicker() else picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            model.onPickerMissing()
        } catch (_: SecurityException) {
            model.onPickerMissing()
        }
    }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun request(action: () -> Unit) {
        if (model.busy) return
        if (editor?.dirty == true) pending = action else action()
    }
    BackHandler { request(onBack) }
    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.studio_discard)) },
            confirmButton = {
                TextButton(onClick = { pending = null; action() }) { Text(stringResource(R.string.studio_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(R.string.studio_no)) }
            },
        )
    }
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        app.parlance.core.designsystem.header.ScreenHeader(
            title = stringResource(R.string.studio_title),
            onBack = { request(onBack) },
            backDescription = stringResource(R.string.studio_back),
            actions = {
                TextButton(onClick = { request(open) }, enabled = !model.busy) { Text(stringResource(R.string.studio_open)) }
            },
        )
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            model.notice?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (editor == null) {
                if (!model.busy) Text(stringResource(R.string.studio_start), Modifier.padding(16.dp))
            } else if (currentPaneLayout() == PaneLayout.TWO_PANE) {
                Row(Modifier.fillMaxSize().testTag("studio_wide"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Preview(model, editor, Modifier.weight(1f).fillMaxHeight())
                    Controls(model, editor, Modifier.weight(1f))
                }
            } else {
                Preview(model, editor, Modifier.weight(0.45f).fillMaxWidth().testTag("studio_cover"))
                Controls(model, editor, Modifier.weight(0.55f))
            }
        }
    }
}

@Composable
private fun Preview(model: StudioViewModel, editor: Editor, modifier: Modifier) {
    var compare by remember(editor) { mutableStateOf(false) }
    val image = if (compare) editor.source.original else model.preview ?: editor.source.original
    val action = stringResource(R.string.studio_switch_view)
    Column(modifier) {
        Image(
            image.asImageBitmap(),
            stringResource(if (compare) R.string.studio_before else R.string.studio_after),
            Modifier.weight(1f).fillMaxWidth().semantics {
                onClick(action) { compare = !compare; true }
            }.pointerInput(editor) {
                detectTapGestures(onPress = {
                    compare = true
                    try { tryAwaitRelease() } finally { compare = false }
                })
            },
        )
        Text(stringResource(R.string.studio_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Controls(model: StudioViewModel, editor: Editor, modifier: Modifier) {
    val stack = editor.stack
    val enabled = !model.busy
    var asking by remember { mutableStateOf(false) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.studio_clean)) },
            text = { Text(stringResource(R.string.studio_clean_note)) },
            confirmButton = {
                TextButton(onClick = { asking = false; model.cleanBackground() }) { Text(stringResource(R.string.studio_clean_send)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.studio_clean_cancel)) } },
        )
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // For a photo from Photos, putting the edit back there is the usual next step.
            val fromPhotos = editor.source.library?.id != null
            Button(enabled = enabled, onClick = { if (fromPhotos) model.addToPhotos() else model.save() }) {
                Text(stringResource(if (fromPhotos) R.string.studio_add else R.string.studio_save))
            }
            OutlinedButton(enabled = enabled, onClick = { if (fromPhotos) model.save() else model.addToPhotos() }) {
                Text(stringResource(if (fromPhotos) R.string.studio_save else R.string.studio_add))
            }
            OutlinedButton(enabled = enabled, onClick = { asking = true }) { Text(stringResource(R.string.studio_clean)) }
            if (model.canPutBack) TextButton(onClick = model::putBack) { Text(stringResource(R.string.studio_put_back)) }
            OutlinedButton(enabled = enabled, onClick = { model.edit { enhance() } }) { Text(stringResource(R.string.studio_auto)) }
            TextButton(enabled = enabled && editor.canUndo, onClick = { model.edit { change { undo() } } }) {
                Text(stringResource(R.string.studio_undo))
            }
            TextButton(enabled = enabled && editor.canRedo, onClick = { model.edit { change { redo() } } }) {
                Text(stringResource(R.string.studio_redo))
            }
            TextButton(enabled = enabled, onClick = { model.edit { change { resetAll() } } }) {
                Text(stringResource(R.string.studio_reset_all))
            }
        }
        Text(stringResource(R.string.studio_crop), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AspectPreset.entries.forEach { preset ->
                val label = when (preset) {
                    AspectPreset.FREE -> stringResource(R.string.studio_free)
                    AspectPreset.SQUARE_1_1 -> "1:1"
                    AspectPreset.PORTRAIT_4_5 -> "4:5"
                    AspectPreset.PORTRAIT_3_4 -> "3:4"
                    AspectPreset.LANDSCAPE_4_3 -> "4:3"
                    AspectPreset.WIDESCREEN_16_9 -> "16:9"
                }
                OutlinedButton(enabled = enabled, onClick = { model.edit { crop(preset) } }) { Text(label) }
            }
            TextButton(enabled = enabled, onClick = { model.edit { change { apply(stack.rotatedClockwise()) } } }) {
                Text(stringResource(R.string.studio_rotate))
            }
            TextButton(enabled = enabled, onClick = {
                model.edit { change { apply(stack.copy(flipHorizontal = !stack.flipHorizontal)) } }
            }) { Text(stringResource(R.string.studio_flip_h)) }
            TextButton(enabled = enabled, onClick = {
                model.edit { change { apply(stack.copy(flipVertical = !stack.flipVertical)) } }
            }) { Text(stringResource(R.string.studio_flip_v)) }
        }
        Adjust(model, AdjustmentKind.EXPOSURE_EV, R.string.studio_exposure_ev, stack.exposureEv) { stack.copy(exposureEv = it) }
        Adjust(model, AdjustmentKind.CONTRAST, R.string.studio_contrast, stack.contrast) { stack.copy(contrast = it) }
        Adjust(model, AdjustmentKind.HIGHLIGHTS, R.string.studio_highlights, stack.highlights) { stack.copy(highlights = it) }
        Adjust(model, AdjustmentKind.SHADOWS, R.string.studio_shadows, stack.shadows) { stack.copy(shadows = it) }
        Adjust(model, AdjustmentKind.TEMPERATURE, R.string.studio_temperature, stack.temperature) { stack.copy(temperature = it) }
        Adjust(model, AdjustmentKind.TINT, R.string.studio_tint, stack.tint) { stack.copy(tint = it) }
        Adjust(model, AdjustmentKind.SATURATION, R.string.studio_saturation, stack.saturation) { stack.copy(saturation = it) }
        Adjust(model, AdjustmentKind.VIBRANCE, R.string.studio_vibrance, stack.vibrance) { stack.copy(vibrance = it) }
        Adjust(model, AdjustmentKind.SHARPNESS, R.string.studio_sharpness, stack.sharpness) { stack.copy(sharpness = it) }
        Adjust(model, AdjustmentKind.NOISE_REDUCTION, R.string.studio_noise_reduction, stack.noiseReduction) { stack.copy(noiseReduction = it) }
        Adjust(model, AdjustmentKind.STRAIGHTEN_DEG, R.string.studio_straighten_deg, stack.straightenDeg) { stack.copy(straightenDeg = it) }
        Adjust(model, AdjustmentKind.INTENSITY, R.string.studio_intensity, stack.intensity) { stack.copy(intensity = it) }
    }
}

@Composable
private fun Adjust(model: StudioViewModel, kind: AdjustmentKind, label: Int, value: Float, edit: (Float) -> EditStack) {
    val title = stringResource(label)
    val reset = stringResource(R.string.studio_reset, title)
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(stringResource(R.string.studio_amount, title, value), Modifier.weight(1f))
        TextButton(
            onClick = { model.edit { change { resetOne(kind) } } },
            enabled = !model.busy && value != kind.defaultValue,
            modifier = Modifier.semantics { contentDescription = reset },
        ) { Text(stringResource(R.string.studio_reset_button)) }
    }
    Slider(
        value = value,
        onValueChange = { amount -> model.edit { drag(edit(amount)) } },
        onValueChangeFinished = { model.edit { commit() } },
        valueRange = kind.min..kind.max,
        enabled = !model.busy,
        modifier = Modifier.semantics { contentDescription = title },
    )
}
