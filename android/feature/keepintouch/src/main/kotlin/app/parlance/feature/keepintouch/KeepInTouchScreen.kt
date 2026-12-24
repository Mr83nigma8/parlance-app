package app.parlance.feature.keepintouch

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.followups.*
import app.parlance.core.model.ConnectionId
import app.parlance.core.designsystem.inputs.DateTimeFields
import app.parlance.core.designsystem.inputs.dateTimeLabel
import java.time.LocalDateTime
import java.time.Instant

@Composable
fun KeepInTouchScreen(onBack: () -> Unit, onOpenReply: (ConnectionId) -> Unit, modifier: Modifier = Modifier) {
    val model = hiltViewModel<KeepInTouchViewModel>()
    LifecycleResumeEffect(model) {
        model.refresh()
        onPauseOrDispose { }
    }
    KeepInTouchContent(model, onBack, onOpenReply, modifier)
}

@Composable
internal fun KeepInTouchContent(
    model: KeepInTouchViewModel, onBack: () -> Unit, onOpenReply: (ConnectionId) -> Unit, modifier: Modifier = Modifier,
) {
    val data = model.data
    val chosen = model.chosen?.let { data?.byId?.get(it.value) }
    val wide = currentPaneLayout() == PaneLayout.TWO_PANE
    BackHandler(enabled = chosen != null) { model.choose(null) }
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (chosen != null) model.choose(null) else onBack() }) { Text(stringResource(R.string.keepintouch_back)) }
            Text(stringResource(R.string.keepintouch_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        if (data == null) {
            Text(stringResource(model.error ?: R.string.keepintouch_loading), Modifier.padding(16.dp))
            if (!model.busy) Button(onClick = model::refresh) { Text(stringResource(R.string.keepintouch_retry)) }
            return@Column
        }
        androidx.compose.runtime.key(chosen?.id) {
            AdaptivePanes(
                modifier = Modifier.weight(1f),
                onePaneModifier = Modifier.testTag("single"),
                secondPaneModifier = Modifier.testTag("detail"),
                contentPadding = PaddingValues(16.dp), spacing = 12.dp,
                first = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) list@{
                        if (chosen != null && !wide) {
                            RecordForm(model, chosen)
                            return@list
                        }
                        Text(stringResource(R.string.keepintouch_explain))
                        if (data.tracker.turns.isEmpty()) Text(stringResource(R.string.keepintouch_empty))
                        for (group in FollowUpGroup.entries) {
                            val entries = data.plan.entriesFor(group)
                            if (entries.isNotEmpty()) Heading(group.title())
                            for (entry in entries) {
                                PersonCard(data, model, entry.personId, stringResource(entry.reason.label()), false, onOpenReply)
                            }
                        }
                        if (data.paused.isNotEmpty()) Heading(R.string.keepintouch_paused)
                        for ((id, turn) in data.paused) {
                            val reason = if (turn.done) stringResource(R.string.keepintouch_paused_done)
                            else stringResource(R.string.keepintouch_paused_until, data.time(checkNotNull(turn.snoozeUntil)))
                            PersonCard(data, model, id, reason, true, onOpenReply)
                        }
                    }
                },
                second = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) picker@{
                        if (chosen != null) {
                            if (wide) RecordForm(model, chosen)
                            return@picker
                        }
                        Heading(R.string.keepintouch_people)
                        if (data.people.isEmpty()) Text(stringResource(R.string.keepintouch_none))
                        data.people.forEach { person ->
                            OutlinedButton(onClick = { model.choose(person.id) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
                                Text(person.label())
                            }
                        }
                        TextButton(onClick = model::refresh, enabled = !model.busy) { Text(stringResource(R.string.keepintouch_refresh)) }
                    }
                },
            )
        }
    }
}

@Composable
private fun Heading(res: Int) = Text(
    stringResource(res), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun Person.label() = name + " · " + (handle ?: stringResource(R.string.keepintouch_number, ordinal))

@Composable
private fun Overview.time(at: Long) = dateTimeLabel(Instant.ofEpochMilli(at).atZone(now.zone).toLocalDateTime())

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonCard(
    data: Overview, model: KeepInTouchViewModel, id: String, reason: String, paused: Boolean, reply: (ConnectionId) -> Unit,
) {
    val person = data.byId.getValue(id)
    val turn = data.tracker.turns.getValue(id)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (id in data.suggestions) {
                Text(stringResource(R.string.keepintouch_suggested), color = MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = { model.open(person.id, reply) }, enabled = !model.busy) { Text(person.label()) }
            Text(reason)
            val last = if (turn.unanswered == 0) R.string.keepintouch_last_them else R.string.keepintouch_last_me
            Text(stringResource(last, data.time(turn.at)), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { model.choose(person.id) }, enabled = !model.busy) { Text(stringResource(R.string.keepintouch_add)) }
                if (paused) {
                    TextButton(onClick = { model.record(person.id, Choice.RESUME) }, enabled = !model.busy) {
                        Text(stringResource(R.string.keepintouch_resume))
                    }
                } else {
                    TextButton(onClick = { model.record(person.id, Choice.SNOOZE) }, enabled = !model.busy) {
                        Text(stringResource(R.string.keepintouch_snooze))
                    }
                    TextButton(onClick = { model.record(person.id, Choice.DONE) }, enabled = !model.busy) {
                        Text(stringResource(R.string.keepintouch_done))
                    }
                }
                TextButton(onClick = { model.record(person.id, Choice.REMOVE) }, enabled = !model.busy) {
                    Text(stringResource(R.string.keepintouch_remove))
                }
            }
        }
    }
}

@Composable
private fun RecordForm(model: KeepInTouchViewModel, person: Person) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.keepintouch_recording, person.label()), style = MaterialTheme.typography.titleMedium)
        Button(enabled = !model.busy, onClick = { model.record(person.id, Choice.ME) }) { Text(stringResource(R.string.keepintouch_me)) }
        Button(enabled = !model.busy, onClick = { model.record(person.id, Choice.THEM) }) { Text(stringResource(R.string.keepintouch_them)) }
        Text(stringResource(R.string.keepintouch_older))
        DateTimeFields(
            model.whenWritten.takeIf { it.isNotBlank() }?.let { LocalDateTime.parse(it, timeFormat) },
            { model.whenWritten = timeFormat.format(it) },
            tag = "earlier",
            latest = java.time.LocalDate.now(),
        )
        model.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        val enabled = !model.busy && model.whenWritten.isNotBlank()
        OutlinedButton(enabled = enabled, onClick = { model.record(person.id, Choice.ME, true) }) {
            Text(stringResource(R.string.keepintouch_past_me))
        }
        OutlinedButton(enabled = enabled, onClick = { model.record(person.id, Choice.THEM, true) }) {
            Text(stringResource(R.string.keepintouch_past_them))
        }
        TextButton(onClick = { model.choose(null) }) { Text(stringResource(R.string.keepintouch_cancel)) }
    }
}

private fun FollowUpGroup.title() = when (this) {
    FollowUpGroup.YOUR_TURN -> R.string.keepintouch_your_turn
    FollowUpGroup.PLANNED -> R.string.keepintouch_planned
    FollowUpGroup.WAITING_ON_THEM -> R.string.keepintouch_waiting
    FollowUpGroup.GONE_QUIET -> R.string.keepintouch_quiet
}

private fun FollowUpReason.label() = when (this) {
    FollowUpReason.THEIR_QUESTION_UNANSWERED -> R.string.keepintouch_question
    FollowUpReason.THEY_WROTE_LAST -> R.string.keepintouch_their_last
    FollowUpReason.PLAN_TO_CONFIRM -> R.string.keepintouch_plan
    FollowUpReason.AFTER_DATE_FOLLOW_UP -> R.string.keepintouch_after
    FollowUpReason.WAITING_FOR_THEIR_REPLY -> R.string.keepintouch_wait
    FollowUpReason.QUIET_CHECK_IN -> R.string.keepintouch_silence
    FollowUpReason.GIVE_SPACE_AFTER_DOUBLE_TEXT -> R.string.keepintouch_space
}
