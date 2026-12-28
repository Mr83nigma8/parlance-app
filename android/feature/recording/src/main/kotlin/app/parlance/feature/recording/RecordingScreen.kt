package app.parlance.feature.recording

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ProfileDetailKind

/** Test tags for the recording screen. */
object RecordingTags {
    const val BACK = "recording_back"
    const val CHOOSE = "recording_choose"
    const val NOTICE = "recording_notice"
    const val PROGRESS = "recording_progress"
    const val CANCEL = "recording_cancel"
    const val FRAMES = "recording_frames"
    const val READ_CHAT = "recording_read_chat"
    const val FIRST_MESSAGES = "recording_first_messages"
    const val BUILD_PROFILE = "recording_build_profile"
    const val SOMEONE_NEW = "recording_someone_new"
    const val NEW_NAME = "recording_new_name"
    const val ADD_PERSON = "recording_add_person"
    const val SAVE_TO_GALLERY = "recording_save_to_gallery"
    const val START_OVER = "recording_start_over"
    const val USE_CHAT = "recording_use_chat"
    const val LEARN_STYLE = "recording_learn_style"
    const val SWAP_SIDES = "recording_swap_sides"
    const val STYLE_UNSURE = "recording_style_unsure"
    const val DETAILS = "recording_details"
    const val OPEN_SETTINGS = "recording_open_settings"

    fun frame(index: Int): String = "recording_frame_$index"

    fun person(id: String): String = "recording_person_$id"

    fun saveDetail(id: Int): String = "recording_save_detail_$id"

    fun dismissDetail(id: Int): String = "recording_dismiss_detail_$id"

    fun platform(id: Int): String = "recording_platform_$id"
}

/**
 * Adds a screen recording (issue #118): choose a video, check the frames the phone picked, then read
 * the chat in it, get first messages about a profile, get suggested details for one person, or save
 * the frames to the gallery. The pictures Parlance's bubble took open here too, ready to check. Every
 * step scrolls as a whole, so it works on the Galaxy Z Fold8's cover screen, upright or sideways,
 * and the frames spread over more columns on the inner screen.
 *
 * @param personId the person whose page it was opened from, or null.
 * @param onChatReady the chat or profile is waiting in its hand-off: open the reply screen, or go back
 *   to Your style.
 * @param forStyle opened from Your style, to learn from his side of a whole conversation.
 */
@Composable
fun RecordingScreen(
    personId: String?,
    onBack: () -> Unit,
    onChatReady: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    forStyle: Boolean = false,
    viewModel: RecordingViewModel = hiltViewModel(),
) {
    LaunchedEffect(viewModel) { viewModel.open(personId, forStyle) }
    LaunchedEffect(viewModel.handedOver) { if (viewModel.handedOver) onChatReady() }
    // Android's photo picker, showing videos only: Parlance gets the chosen one and nothing else.
    val picker = rememberLauncherForActivityResult(remember { ActivityResultContracts.PickVisualMedia() }) { viewModel.onPicked(it) }
    val choose = {
        try {
            picker.launch(PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly).build())
        } catch (missing: ActivityNotFoundException) {
            viewModel.onPickerMissing()
        }
    }
    val step = viewModel.step
    BackHandler(enabled = step != RecordingStep.PICK && step != RecordingStep.REVIEW) { viewModel.onBack() }

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(onBack = { if (!viewModel.onBack()) onBack() })
        when (step) {
            RecordingStep.PICK -> Page { PickStep(viewModel, choose) }
            RecordingStep.FINDING_FRAMES -> Page {
                val percent = (viewModel.progress * 100).toInt()
                val secondsLeft = viewModel.findingSecondsLeft
                val timeLeft = when {
                    secondsLeft == null -> null
                    secondsLeft < 60L -> stringResource(R.string.recording_time_left_seconds, secondsLeft)
                    secondsLeft < 90L -> stringResource(R.string.recording_time_left_one_minute)
                    else -> stringResource(R.string.recording_time_left_minutes, (secondsLeft + 30L) / 60L)
                }
                Working(
                    text = stringResource(R.string.recording_finding, percent),
                    note = listOfNotNull(timeLeft, stringResource(R.string.recording_finding_note)).joinToString(" "),
                    progress = viewModel.progress,
                    onCancel = { viewModel.onBack() },
                )
            }
            RecordingStep.REVIEW -> ReviewStep(viewModel, onOpenSettings)
            RecordingStep.READING -> Page {
                val (done, all) = viewModel.reading
                Working(
                    text = stringResource(R.string.recording_reading, minOf(done + 1, all), all),
                    note = null,
                    progress = done.toFloat() / maxOf(1, all),
                    onCancel = { viewModel.onBack() },
                )
            }
            RecordingStep.CHAT_READY -> Page {
                if (viewModel.forStyle) {
                    StyleReadyStep(viewModel) { if (viewModel.onLearnStyle()) onChatReady() }
                } else {
                    ChatReadyStep(viewModel) { if (viewModel.onUseChat()) onChatReady() }
                }
            }
            RecordingStep.CHOOSE_PERSON -> Page { ChoosePersonStep(viewModel) }
            RecordingStep.NEW_PERSON -> Page { NewPersonStep(viewModel) }
            RecordingStep.DETAILS -> Page { DetailsStep(viewModel, onDone = onBack) }
        }
    }
}

@Composable
private fun TopBar(onBack: () -> Unit) {
    app.parlance.core.designsystem.header.ScreenHeader(
        title = stringResource(R.string.recording_title),
        onBack = onBack,
        backDescription = stringResource(R.string.recording_back),
        backTag = RecordingTags.BACK,
    )
}

@Composable
private fun Page(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content() }
    }
}

@Composable
private fun PickStep(viewModel: RecordingViewModel, onChoose: () -> Unit) {
    val name = viewModel.person?.name
    Text(
        text = when {
            viewModel.forStyle -> stringResource(R.string.recording_pick_style)
            name != null -> stringResource(R.string.recording_pick_person, name)
            else -> stringResource(R.string.recording_pick)
        },
        style = MaterialTheme.typography.bodyLarge,
    )
    Text(text = stringResource(if (viewModel.forStyle) R.string.recording_tips_style else R.string.recording_tips), style = MaterialTheme.typography.bodyMedium)
    viewModel.notice?.let { NoticeText(it) }
    Button(onClick = onChoose, modifier = Modifier.testTag(RecordingTags.CHOOSE)) { Text(stringResource(R.string.recording_choose)) }
    Text(
        text = stringResource(R.string.recording_privacy),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Working(text: String, note: String?, progress: Float, onCancel: () -> Unit) {
    Text(text = text, style = MaterialTheme.typography.bodyLarge)
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().testTag(RecordingTags.PROGRESS))
    if (note != null) Text(text = note, style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(RecordingTags.CANCEL)) { Text(stringResource(R.string.recording_cancel)) }
}

/** The frames, with everything that can be done with them above, so the buttons are always one scroll to the top away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewStep(viewModel: RecordingViewModel, onOpenSettings: () -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        state = rememberLazyGridState(),
        modifier = Modifier.fillMaxSize().testTag(RecordingTags.FRAMES),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(modifier = Modifier.widthIn(max = MaxContentWidth), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val ticked = viewModel.ticked.size
                Text(
                    text = stringResource(R.string.recording_review, ticked, viewModel.frames.size),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(text = stringResource(R.string.recording_review_note), style = MaterialTheme.typography.bodyMedium)
                if (viewModel.leftOut > 0) {
                    Text(
                        text = pluralStringResource(R.plurals.recording_left_out, viewModel.leftOut, viewModel.leftOut),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                viewModel.notice?.let { notice ->
                    NoticeText(notice)
                    if (notice is RecordingNotice.Gemini && notice.problem.fixedInSettings()) {
                        TextButton(onClick = onOpenSettings, modifier = Modifier.testTag(RecordingTags.OPEN_SETTINGS)) {
                            Text(stringResource(R.string.recording_open_settings))
                        }
                    }
                }
                val name = viewModel.person?.name
                val requests = if (viewModel.forPerson) viewModel.profileRequests else viewModel.chatRequests
                if (requests > 0) {
                    val uses = pluralStringResource(R.plurals.recording_requests, requests, requests, viewModel.requestsLeft)
                    Text(
                        text = if (viewModel.forStyle) uses else "$uses ${stringResource(R.string.recording_requests_more)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!viewModel.forPerson) {
                        Button(onClick = viewModel::onReadChat, enabled = ticked > 0, modifier = Modifier.testTag(RecordingTags.READ_CHAT)) {
                            Text(stringResource(R.string.recording_read_chat))
                        }
                        if (!viewModel.forStyle) {
                            FirstMessagesButton(viewModel, enabled = ticked > 0)
                            OutlinedButton(
                                onClick = viewModel::onBuildProfile,
                                enabled = ticked > 0,
                                modifier = Modifier.testTag(RecordingTags.BUILD_PROFILE),
                            ) {
                                Text(stringResource(R.string.recording_build_profile))
                            }
                        }
                    } else {
                        Button(
                            onClick = viewModel::onBuildProfile,
                            enabled = ticked > 0 && name != null,
                            modifier = Modifier.testTag(RecordingTags.BUILD_PROFILE),
                        ) {
                            Text(
                                if (name != null) {
                                    stringResource(R.string.recording_suggest_for, name)
                                } else {
                                    stringResource(R.string.recording_build_profile)
                                },
                            )
                        }
                        FirstMessagesButton(viewModel, enabled = ticked > 0 && name != null)
                    }
                    OutlinedButton(
                        onClick = viewModel::onSaveToGallery,
                        enabled = ticked > 0 && !viewModel.savingToGallery,
                        modifier = Modifier.testTag(RecordingTags.SAVE_TO_GALLERY),
                    ) {
                        Text(stringResource(R.string.recording_save_to_gallery))
                    }
                    if (!viewModel.fromBubble) {
                        TextButton(onClick = viewModel::onStartOver, modifier = Modifier.testTag(RecordingTags.START_OVER)) {
                            Text(stringResource(R.string.recording_start_over))
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.recording_review_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (viewModel.fromBubble) {
                    Text(
                        text = stringResource(R.string.recording_skip_check),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(count = viewModel.frames.size) { index ->
            FrameCard(index, viewModel.frames[index], ticked = index in viewModel.ticked, onTick = { viewModel.onTick(index) })
        }
    }
}

/** What he'd say first to the person in these pictures, written in Reply ideas. */
@Composable
private fun FirstMessagesButton(viewModel: RecordingViewModel, enabled: Boolean) {
    Button(onClick = viewModel::onWriteFirstMessages, enabled = enabled, modifier = Modifier.testTag(RecordingTags.FIRST_MESSAGES)) {
        Text(stringResource(R.string.recording_first_messages))
    }
}

@Composable
private fun FrameCard(index: Int, frame: RecordedFrame, ticked: Boolean, onTick: () -> Unit) {
    OutlinedCard(
        modifier = Modifier
            .testTag(RecordingTags.frame(index))
            .toggleable(value = ticked, role = Role.Checkbox, onValueChange = { onTick() }),
    ) {
        Image(
            bitmap = frame.thumbnail,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alpha = if (ticked) 1f else 0.35f,
            modifier = Modifier.fillMaxWidth().aspectRatio(frame.thumbnail.width.toFloat() / frame.thumbnail.height),
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            // The whole card is the checkbox.
            Checkbox(checked = ticked, onCheckedChange = null, modifier = Modifier.padding(8.dp))
            Text(stringResource(R.string.recording_frame, index + 1), style = MaterialTheme.typography.labelLarge)
        }
        if (frame.gapBefore) {
            Text(
                text = stringResource(R.string.recording_gap),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun ChatReadyStep(viewModel: RecordingViewModel, onUse: () -> Unit) {
    val chat = viewModel.chat ?: return
    Text(
        text = pluralStringResource(R.plurals.recording_chat_ready, chat.messages.size, chat.messages.size),
        style = MaterialTheme.typography.titleMedium,
    )
    if (chat.gapsAfter.isNotEmpty()) {
        Text(text = stringResource(R.string.recording_chat_gaps), style = MaterialTheme.typography.bodyMedium)
        chat.gapsAfter.forEach { quote ->
            Text(text = stringResource(R.string.recording_chat_gap_after, quote), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (chat.unsureSenders > 0) {
        Text(
            text = pluralStringResource(R.plurals.recording_chat_unsure, chat.unsureSenders, chat.unsureSenders),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Button(onClick = onUse, modifier = Modifier.testTag(RecordingTags.USE_CHAT)) { Text(stringResource(R.string.recording_use_chat)) }
}

/** Which messages Parlance takes as his, with a few to check, before Your style learns from them. */
@Composable
private fun StyleReadyStep(viewModel: RecordingViewModel, onLearn: () -> Unit) {
    val all = viewModel.chat?.messages?.size ?: return
    val mine = viewModel.ownMessages
    Text(
        text = pluralStringResource(R.plurals.recording_chat_ready, all, all),
        style = MaterialTheme.typography.titleMedium,
    )
    val unsure = viewModel.chat?.unsureSenders ?: 0
    if (unsure > 0) {
        Text(
            text = pluralStringResource(R.plurals.recording_style_unsure, unsure, unsure),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(RecordingTags.STYLE_UNSURE),
        )
    }
    if (mine.isEmpty()) {
        Text(text = stringResource(R.string.recording_style_none), style = MaterialTheme.typography.bodyLarge)
    } else {
        Text(text = stringResource(R.string.recording_style_check), style = MaterialTheme.typography.bodyLarge)
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                viewModel.ownExamples.forEach {
                    Text(text = "“$it”", style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Button(onClick = onLearn, modifier = Modifier.testTag(RecordingTags.LEARN_STYLE)) {
            Text(pluralStringResource(R.plurals.recording_style_learn, mine.size, mine.size))
        }
    }
    OutlinedButton(onClick = viewModel::onSwapSides, modifier = Modifier.testTag(RecordingTags.SWAP_SIDES)) {
        Text(stringResource(R.string.recording_style_swap))
    }
    Text(
        text = stringResource(R.string.recording_style_privacy),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ChoosePersonStep(viewModel: RecordingViewModel) {
    Text(text = stringResource(R.string.recording_choose_person), style = MaterialTheme.typography.titleMedium)
    Button(onClick = viewModel::onSomeoneNew, modifier = Modifier.fillMaxWidth().testTag(RecordingTags.SOMEONE_NEW)) {
        Text(stringResource(R.string.recording_someone_new))
    }
    viewModel.people.forEach { person ->
        OutlinedButton(
            onClick = { viewModel.onChoosePerson(person.id) },
            modifier = Modifier.fillMaxWidth().testTag(RecordingTags.person(person.id.value)),
        ) {
            Text(person.name)
        }
    }
}

/** The pictures have been read, and this is who they're about: check the name before they're added. */
@Composable
private fun NewPersonStep(viewModel: RecordingViewModel) {
    Text(text = stringResource(R.string.recording_new_person), style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        value = viewModel.newName,
        onValueChange = viewModel::onNewNameChange,
        label = { Text(stringResource(R.string.recording_new_name)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag(RecordingTags.NEW_NAME),
    )
    viewModel.notice?.let { NoticeText(it) }
    Button(
        onClick = viewModel::onAddPerson,
        enabled = viewModel.newName.isNotBlank() && !viewModel.addingPerson,
        modifier = Modifier.testTag(RecordingTags.ADD_PERSON),
    ) {
        Text(stringResource(R.string.recording_add_person))
    }
    Text(
        text = stringResource(R.string.recording_new_person_note),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun DetailsStep(viewModel: RecordingViewModel, onDone: () -> Unit) {
    val name = viewModel.person?.name.orEmpty()
    Text(text = stringResource(R.string.recording_details_title, name), style = MaterialTheme.typography.titleMedium)
    viewModel.notice?.let { NoticeText(it) }
    Text(text = stringResource(R.string.recording_details_note), style = MaterialTheme.typography.bodyMedium)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag(RecordingTags.DETAILS)) {
        viewModel.details.filter { it.status != DetailStatus.DISMISSED }.forEach { DetailCard(it, name, viewModel) }
    }
    Button(onClick = onDone) { Text(stringResource(R.string.recording_done)) }
}

@Composable
private fun DetailCard(detail: DetailOffer, person: String, viewModel: RecordingViewModel) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            detail.frames.firstOrNull()?.let(viewModel.frames::getOrNull)?.let { frame ->
                Image(
                    bitmap = frame.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.width(88.dp).aspectRatio(frame.thumbnail.width.toFloat() / frame.thumbnail.height),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(detail.kind.label()), style = MaterialTheme.typography.labelLarge)
                Text(detail.text, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = stringResource(R.string.recording_detail_from, detail.frames.joinToString { "${it + 1}" }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (detail.replaces != null) {
                    Text(stringResource(R.string.recording_detail_differs), style = MaterialTheme.typography.bodySmall)
                }
                if (detail.status == DetailStatus.SAVED) {
                    Text(
                        text = stringResource(R.string.recording_detail_saved, person),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    DetailActions(detail, person, viewModel)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailActions(detail: DetailOffer, person: String, viewModel: RecordingViewModel) {
    if (detail.kind == ProfileDetailKind.USERNAME) {
        OutlinedTextField(
            value = detail.platform,
            onValueChange = { viewModel.onPlatformChange(detail.id, it) },
            label = { Text(stringResource(R.string.recording_platform)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag(RecordingTags.platform(detail.id)),
        )
    }
    detail.error?.let { error ->
        Text(
            text = stringResource(
                when (error) {
                    DetailError.NEEDS_PLATFORM -> R.string.recording_needs_platform
                    DetailError.TAKEN -> R.string.recording_taken
                    DetailError.FAILED -> R.string.recording_not_saved
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
    val offered = detail.status == DetailStatus.OFFERED
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { viewModel.onSaveDetail(detail.id) },
            enabled = offered,
            modifier = Modifier.testTag(RecordingTags.saveDetail(detail.id)),
        ) {
            Text(
                when {
                    detail.kind == ProfileDetailKind.USERNAME -> stringResource(R.string.recording_link_to, person)
                    detail.kind == ProfileDetailKind.NAME -> stringResource(R.string.recording_use_name)
                    detail.replaces != null -> stringResource(R.string.recording_replace)
                    else -> stringResource(R.string.recording_save_detail)
                },
            )
        }
        TextButton(
            onClick = { viewModel.onDismissDetail(detail.id) },
            enabled = offered,
            modifier = Modifier.testTag(RecordingTags.dismissDetail(detail.id)),
        ) {
            Text(stringResource(R.string.recording_dismiss))
        }
    }
}

@Composable
private fun NoticeText(notice: RecordingNotice) {
    val good = notice is RecordingNotice.Added || notice is RecordingNotice.AlreadyInPeople ||
        (notice is RecordingNotice.Saved && notice.saved == notice.asked)
    Text(
        text = when (notice) {
            RecordingNotice.TooLong -> stringResource(R.string.recording_too_long)
            RecordingNotice.TooLongForStyle -> stringResource(R.string.recording_too_long_style)
            RecordingNotice.NothingClear -> stringResource(R.string.recording_nothing_clear)
            RecordingNotice.Unreadable -> stringResource(R.string.recording_unreadable)
            RecordingNotice.NoPicker -> stringResource(R.string.recording_no_picker)
            RecordingNotice.NoMessages -> stringResource(R.string.recording_no_messages)
            RecordingNotice.NoMessagesForStyle -> stringResource(R.string.recording_no_messages_style)
            RecordingNotice.NoDetails -> stringResource(R.string.recording_no_details)
            RecordingNotice.NothingNew -> stringResource(R.string.recording_nothing_new)
            RecordingNotice.Under18 -> stringResource(R.string.recording_under_18)
            RecordingNotice.VaultUnavailable -> stringResource(R.string.recording_vault_unavailable)
            is RecordingNotice.Added -> stringResource(R.string.recording_added, notice.name)
            is RecordingNotice.AlreadyInPeople -> stringResource(R.string.recording_already_in_people, notice.name)
            is RecordingNotice.Saved ->
                if (good) {
                    pluralStringResource(R.plurals.recording_saved, notice.saved, notice.saved)
                } else {
                    stringResource(R.string.recording_saved_some, notice.saved, notice.asked)
                }
            is RecordingNotice.Gemini -> problemText(notice.problem)
        },
        style = MaterialTheme.typography.bodyLarge,
        color = if (good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag(RecordingTags.NOTICE),
    )
}

@Composable
private fun problemText(problem: GeminiProblem): String = when (problem) {
    GeminiProblem.NoKey -> stringResource(R.string.recording_problem_no_key)
    GeminiProblem.KeyUnreadable -> stringResource(R.string.recording_problem_key_unreadable)
    GeminiProblem.KeyRejected -> stringResource(R.string.recording_problem_key_rejected)
    is GeminiProblem.DailyLimitReached -> stringResource(R.string.recording_problem_daily_limit, problem.limit)
    GeminiProblem.QuotaExhausted -> stringResource(R.string.recording_problem_quota)
    GeminiProblem.NoConnection -> stringResource(R.string.recording_problem_no_connection)
    GeminiProblem.NeedsUpdate -> stringResource(R.string.recording_problem_needs_update)
    GeminiProblem.Blocked -> stringResource(R.string.recording_problem_blocked)
    GeminiProblem.Unavailable -> stringResource(R.string.recording_problem_unavailable)
}

private fun GeminiProblem.fixedInSettings(): Boolean = when (this) {
    GeminiProblem.NoKey, GeminiProblem.KeyUnreadable, GeminiProblem.KeyRejected, is GeminiProblem.DailyLimitReached -> true
    else -> false
}

private fun ProfileDetailKind.label(): Int = when (this) {
    ProfileDetailKind.NAME -> R.string.recording_kind_name
    ProfileDetailKind.USERNAME -> R.string.recording_kind_username
    ProfileDetailKind.AGE -> R.string.recording_kind_age
    ProfileDetailKind.BIRTHDAY -> R.string.recording_kind_birthday
    ProfileDetailKind.BIO -> R.string.recording_kind_bio
    ProfileDetailKind.INTEREST -> R.string.recording_kind_interest
    ProfileDetailKind.HOBBY -> R.string.recording_kind_hobby
    ProfileDetailKind.FAVORITE -> R.string.recording_kind_favorite
    ProfileDetailKind.PREFERENCE -> R.string.recording_kind_preference
    ProfileDetailKind.GOAL -> R.string.recording_kind_goal
}
