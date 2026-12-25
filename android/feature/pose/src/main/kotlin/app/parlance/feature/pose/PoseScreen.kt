package app.parlance.feature.pose

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.designsystem.header.ScreenHeader
import app.parlance.core.pose.PoseInstructionType
import java.util.Locale

@Composable
fun PoseScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val model = hiltViewModel<PoseViewModel>()
    val context = LocalContext.current
    val activity = LocalActivity.current
    var tabletop by remember { mutableStateOf(false) }
    LaunchedEffect(activity) {
        if (activity != null) {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
                tabletop = info.displayFeatures.filterIsInstance<FoldingFeature>().any {
                    it.orientation == FoldingFeature.Orientation.HORIZONTAL && it.state == FoldingFeature.State.HALF_OPENED
                }
            }
        }
    }
    fun allowed() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        model.notice = if (it) null else R.string.pose_denied
    }
    LifecycleResumeEffect(context) {
        granted = allowed()
        if (granted && model.notice == R.string.pose_denied) model.notice = null
        onPauseOrDispose { model.stop() }
    }
    // No bundled model with verified zero reporting. Never infer readiness from a timer.
    PoseContent(model, onBack, granted, { permission.launch(Manifest.permission.CAMERA) }, tabletop, null, modifier)
}

@Composable
internal fun PoseContent(
    model: PoseViewModel, onBack: () -> Unit, granted: Boolean, request: () -> Unit,
    tabletop: Boolean, finder: LandmarkFinder?, modifier: Modifier = Modifier,
) {
    var shutter by remember { mutableStateOf<(suspend () -> Bitmap)?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val count = model.countdown
    val review = model.pictures.firstOrNull()?.takeIf { count == null }
    fun back() {
        when {
            count != null -> model.stop()
            model.saving -> return
            review != null -> confirm = true
            else -> onBack()
        }
    }
    BackHandler { back() }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.pose_confirm)) },
            confirmButton = { TextButton(onClick = {
                repeat(model.pictures.size) { model.discard() }
                confirm = false
                onBack()
            }) { Text(stringResource(R.string.pose_delete_shot)) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.pose_stay)) } },
        )
    }
    val prompt = when {
        count == 0 -> stringResource(R.string.pose_taking)
        count != null -> count.toString()
        model.instruction != null -> stringResource(checkNotNull(model.instruction).words())
        else -> null
    }
    if (model.spoken && review == null && granted) OfflineVoice(prompt, model)
    // Move the camera binding across the hinge without disposing it or resetting a countdown.
    val camera = remember(model, finder) {
        movableContentOf { LiveCamera(model, finder, { shutter = it }, Modifier.fillMaxSize()) }
    }
    val preview: @Composable (Modifier) -> Unit = { area ->
        Box(area, contentAlignment = Alignment.Center) {
            when {
                review != null -> Image(review.asImageBitmap(), stringResource(R.string.pose_shot), Modifier.fillMaxSize())
                granted -> camera()
                else -> Text(stringResource(R.string.pose_why), Modifier.padding(16.dp))
            }
            if (prompt != null) {
                Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                    Text(prompt, Modifier.padding(12.dp), style = MaterialTheme.typography.displaySmall)
                }
            }
        }
    }
    val controls: @Composable (Modifier) -> Unit = { area ->
        Column(area.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            model.notice?.let { Text(stringResource(it)) }
            when {
                review != null -> {
                    Text(stringResource(R.string.pose_left, model.pictures.size))
                    Button(enabled = !model.saving, onClick = model::keep) { Text(stringResource(R.string.pose_keep)) }
                    OutlinedButton(enabled = !model.saving, onClick = model::addToPhotos) { Text(stringResource(R.string.pose_add)) }
                    OutlinedButton(enabled = !model.saving, onClick = model::discard) { Text(stringResource(R.string.pose_delete_shot)) }
                }
                !granted -> Button(onClick = request) { Text(stringResource(R.string.pose_open)) }
                count != null -> Button(onClick = model::stop) { Text(stringResource(R.string.pose_cancel)) }
                else -> Options(model, shutter, finder != null)
            }
        }
    }
    val header: @Composable () -> Unit = {
        ScreenHeader(stringResource(R.string.pose_title), onBack = ::back, backDescription = stringResource(R.string.pose_back))
    }
    val area = modifier.fillMaxSize().safeDrawingPadding()
    if (tabletop) {
        // Two equal halves, so the fold falls between the picture and the buttons.
        Column(area.testTag("tabletop")) {
            Column(Modifier.weight(1f)) {
                header()
                preview(Modifier.weight(1f).fillMaxWidth())
            }
            Spacer(Modifier.height(24.dp))
            controls(Modifier.weight(1f).fillMaxWidth())
        }
    } else {
        val wide = currentPaneLayout() == PaneLayout.TWO_PANE
        Column(area.testTag(if (wide) "wide" else "single")) {
            header()
            if (wide) {
                Row(Modifier.weight(1f)) {
                    preview(Modifier.weight(1f).fillMaxHeight())
                    controls(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                preview(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(model: PoseViewModel, shutter: (suspend () -> Bitmap)?, guidance: Boolean) {
    if (shutter == null && model.notice == R.string.pose_failed) {
        Button(onClick = model::retry) { Text(stringResource(R.string.pose_retry)) }
    }
    Button(enabled = shutter != null, onClick = { shutter?.let { model.start(it) } }) {
        Text(stringResource(R.string.pose_capture))
    }
    OutlinedButton(onClick = model::swap) {
        Text(stringResource(if (model.front) R.string.pose_rear else R.string.pose_front))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (time in listOf(3, 5, 10)) {
            FilterChip(model.timer == time, { model.timer = time }, { Text(stringResource(R.string.pose_count, time)) })
        }
    }
    FilterChip(model.burst, { model.burst = !model.burst }, { Text(stringResource(R.string.pose_burst)) })
    FilterChip(model.spoken, { model.spoken = !model.spoken }, { Text(stringResource(R.string.pose_speak)) })
    if (guidance) {
        FilterChip(model.automatic, { model.automatic = !model.automatic }, { Text(stringResource(R.string.pose_auto_pose)) })
    } else {
        Text(stringResource(R.string.pose_manual))
        OutlinedButton(enabled = shutter != null, onClick = { shutter?.let { model.start(it, timedSeries = true) } }) {
            Text(stringResource(R.string.pose_auto))
        }
    }
}

@Composable
private fun OfflineVoice(prompt: String?, model: PoseViewModel) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf<Int?>(null) }
    val tts = remember(context) { TextToSpeech(context) { ready = it } }
    DisposableEffect(tts) { onDispose { tts.stop(); tts.shutdown() } }
    LaunchedEffect(ready, prompt) {
        if (ready == null) return@LaunchedEffect
        val voice = if (ready == TextToSpeech.SUCCESS) tts.voices?.firstOrNull {
            !it.isNetworkConnectionRequired && it.locale.language == Locale.getDefault().language &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        } else null
        if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS) {
            model.spoken = false
            model.notice = R.string.pose_offline
        } else if (prompt != null) {
            tts.speak(prompt, TextToSpeech.QUEUE_FLUSH, null, "pose")
        } else tts.stop()
    }
}

private fun PoseInstructionType.words() = when (this) {
    PoseInstructionType.SUBJECT_NOT_VISIBLE -> R.string.pose_subject_not_visible
    PoseInstructionType.SHOW_FULL_BODY -> R.string.pose_show_full_body
    PoseInstructionType.STEP_BACK -> R.string.pose_step_back
    PoseInstructionType.STEP_CLOSER -> R.string.pose_step_closer
    PoseInstructionType.MORE_HEADROOM -> R.string.pose_more_headroom
    PoseInstructionType.LESS_HEADROOM -> R.string.pose_less_headroom
    PoseInstructionType.DONT_CROP_AT_KNEES -> R.string.pose_dont_crop_at_knees
    PoseInstructionType.DONT_CROP_AT_ANKLES -> R.string.pose_dont_crop_at_ankles
    PoseInstructionType.DONT_CROP_AT_ELBOWS -> R.string.pose_dont_crop_at_elbows
    PoseInstructionType.MOVE_LEFT -> R.string.pose_move_left
    PoseInstructionType.MOVE_RIGHT -> R.string.pose_move_right
    PoseInstructionType.RAISE_CAMERA -> R.string.pose_raise_camera
    PoseInstructionType.LOWER_CAMERA -> R.string.pose_lower_camera
    PoseInstructionType.STRAIGHTEN_POSTURE -> R.string.pose_straighten_posture
    PoseInstructionType.RELAX_SHOULDERS -> R.string.pose_relax_shoulders
    PoseInstructionType.TILT_HEAD_LEFT -> R.string.pose_tilt_head_left
    PoseInstructionType.TILT_HEAD_RIGHT -> R.string.pose_tilt_head_right
    PoseInstructionType.CHIN_UP -> R.string.pose_chin_up
    PoseInstructionType.CHIN_DOWN -> R.string.pose_chin_down
    PoseInstructionType.SHOW_HANDS -> R.string.pose_show_hands
}
