package app.parlance.feature.safedate

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.parlance.core.checkin.Place
import app.parlance.core.checkin.State
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.inputs.DateTimeFields
import app.parlance.core.designsystem.inputs.dateTimeLabel
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.delay

@Composable
fun SafeDateScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val model = hiltViewModel<SafeDateViewModel>()
    val context = LocalContext.current
    val message = stringResource(R.string.safedate_sms)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.activate() }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, model) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                model.sync()
                delay(if (model.snapshot?.session == null) 30_000L else 5_000L)
            }
        }
    }
    SafeDateContent(
        model.draft, { model.draft = it }, model.snapshot, model.error, !model.running, onBack,
        start = {
            model.prepare {
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else model.activate()
            }
        },
        act = { model.sync(it) },
        contact = { phone ->
            try {
                context.startActivity(draftIntent(phone, message))
            } catch (_: Exception) { model.error = R.string.safedate_no_app }
        },
        modifier = modifier,
    )
}

internal fun draftIntent(phone: String, text: String) =
    Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null)).putExtra("sms_body", text)

@Composable
internal fun SafeDateContent(
    draft: Draft, update: (Draft) -> Unit, snapshot: TimerSnapshot?, error: Int?, enabled: Boolean,
    onBack: () -> Unit, start: () -> Unit, act: (Action?) -> Unit, contact: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val session = snapshot?.session
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        app.parlance.core.designsystem.header.ScreenHeader(
            title = stringResource(R.string.safedate_title),
            onBack = onBack,
            backDescription = stringResource(R.string.safedate_back),
        )
        AdaptivePanes(
            modifier = Modifier.weight(1f),
            onePaneModifier = Modifier.testTag("single"),
            secondPaneModifier = Modifier.testTag("detail"),
            contentPadding = PaddingValues(16.dp), spacing = 12.dp,
            first = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                    if (error == R.string.safedate_problem) {
                        OutlinedButton(enabled = enabled, onClick = { act(null) }) { Text(stringResource(R.string.safedate_retry)) }
                    }
                    when {
                        session != null && snapshot != null -> Countdown(session, snapshot.now, contact)
                        snapshot != null -> PlanFields(draft, update)
                        error == null -> Text(stringResource(R.string.safedate_waiting))
                    }
                }
            },
            second = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (session != null && snapshot != null) {
                        if (!snapshot.alerts) Text(stringResource(R.string.safedate_blocked), color = MaterialTheme.colorScheme.error)
                        val status = session.status(snapshot.now)
                        val due = status.state in listOf(State.CHECK_IN_DUE, State.OVERDUE)
                        for ((action, label) in listOf(
                            Action.OK to R.string.safedate_ok, Action.SNOOZE to R.string.safedate_snooze,
                            Action.EXTEND to R.string.safedate_extend, Action.END to R.string.safedate_end,
                        )) {
                            val available = when (action) {
                                Action.OK -> due
                                Action.SNOOZE -> session.canSnooze(snapshot.now)
                                else -> true
                            }
                            Button(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                                enabled = enabled && available, onClick = { act(action) },
                            ) { Text(stringResource(label), style = MaterialTheme.typography.titleMedium) }
                        }
                    } else {
                        OutlinedTextField(
                            draft.name, { update(draft.copy(name = it)) }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.safedate_name)) }, singleLine = true,
                        )
                        OutlinedTextField(
                            draft.number, { update(draft.copy(number = it)) }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.safedate_phone)) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        )
                    }
                    Text(stringResource(R.string.safedate_privacy))
                    Text(stringResource(R.string.safedate_timing))
                    Text(stringResource(R.string.safedate_emergency), style = MaterialTheme.typography.titleMedium)
                    if (session == null && snapshot != null) {
                        Button(enabled = enabled, onClick = start) { Text(stringResource(R.string.safedate_turn)) }
                    }
                }
            },
        )
    }
}

@Composable
private fun Countdown(session: Session, now: Instant, contact: (String) -> Unit) {
    val status = session.status(now)
    fun minutes(until: Instant) = (Duration.between(now, until).seconds.coerceAtLeast(0) + 59) / 60
    val title = when (status.state) {
        State.OVERDUE -> stringResource(R.string.safedate_late)
        State.CHECK_IN_DUE -> stringResource(R.string.safedate_due)
        State.SCHEDULED -> stringResource(R.string.safedate_scheduled, minutes(Instant.ofEpochMilli(session.start)))
        else -> stringResource(R.string.safedate_remaining, minutes(status.nextCheckIn ?: status.expectedEnd))
    }
    Text(title, style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.safedate_ends, dateTimeLabel(status.expectedEnd.atZone(ZoneId.systemDefault()).toLocalDateTime())))
    if (status.proposal != null && session.phone.isNotBlank()) {
        OutlinedButton(onClick = { contact(session.phone) }) {
            Text(stringResource(R.string.safedate_draft, session.name.ifBlank { session.phone }))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanFields(value: Draft, update: (Draft) -> Unit) {
    Text(stringResource(R.string.safedate_where))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((place, label) in listOf(
            Place.PUBLIC to R.string.safedate_public_place,
            Place.PRIVATE to R.string.safedate_private_place,
            Place.UNKNOWN to R.string.safedate_unknown,
        )) {
            FilterChip(value.place == place, { update(value.copy(place = place)) }, { Text(stringResource(label)) })
        }
    }
    FilterChip(value.first, { update(value.copy(first = !value.first)) }, { Text(stringResource(R.string.safedate_first)) })
    if (value.suggestsPublic()) Text(stringResource(R.string.safedate_advice))
    Text(stringResource(R.string.safedate_start))
    DateTimeFields(LocalDateTime.parse(value.start, dateFormat), {
        update(value.copy(start = dateFormat.format(it)))
    }, "safe_start")
    Text(stringResource(R.string.safedate_finish))
    DateTimeFields(LocalDateTime.parse(value.end, dateFormat), {
        update(value.copy(end = dateFormat.format(it)))
    }, "safe_end")
    Text(stringResource(R.string.safedate_how))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(15, 30, 60).forEach { minutes ->
            FilterChip(value.minutes == minutes, { update(value.copy(minutes = minutes)) }, {
                Text(stringResource(R.string.safedate_min, minutes))
            })
        }
    }
}
