package app.parlance.feature.dashboard

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

private enum class EditorPicker { DATE, TIME }

private enum class QuietPicker { START, END }

/** Writing a reminder. The text stays in the ViewModel, never in Android's saved state. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.EditorPage(viewModel: DashboardViewModel) {
    val draft = viewModel.draft ?: return
    var picker by remember { mutableStateOf<EditorPicker?>(null) }
    Panes(
        first = {
            OutlinedTextField(
                value = draft.text,
                onValueChange = viewModel::onText,
                label = { Text(stringResource(R.string.dashboard_text_label)) },
                modifier = Modifier.fillMaxWidth().testTag(DashboardTags.TEXT),
            )
            Heading(stringResource(R.string.dashboard_when))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker = EditorPicker.DATE }, modifier = Modifier.testTag(DashboardTags.DATE)) {
                    Text(dayText(draft.date))
                }
                OutlinedButton(onClick = { picker = EditorPicker.TIME }, modifier = Modifier.testTag(DashboardTags.TIME)) {
                    Text(timeText(draft.time))
                }
            }
            viewModel.state?.quietHours.heldUntil(draft.time)?.let {
                Note(stringResource(R.string.dashboard_in_quiet_hours, timeText(it)))
            }
            if (viewModel.state?.notificationsOn != true) Note(stringResource(R.string.dashboard_off_while_writing))
            NoticeText(viewModel.notice)
            Button(
                onClick = viewModel::onSave,
                enabled = draft.text.isNotBlank() && !viewModel.saving,
                modifier = Modifier.testTag(DashboardTags.SAVE),
            ) {
                Text(stringResource(R.string.dashboard_save))
            }
        },
        second = {
            Heading(stringResource(R.string.dashboard_who))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PersonChip(null, stringResource(R.string.dashboard_nobody), viewModel)
                viewModel.lists.people.sortedBy { it.name.lowercase() }.forEach { PersonChip(it.id, it.name, viewModel) }
            }
        },
    )
    when (picker) {
        EditorPicker.DATE -> DateDialog(draft.date, earliest = viewModel.today, onDismiss = { picker = null }, onChoose = viewModel::onDate)
        EditorPicker.TIME -> TimeDialog(draft.time, onDismiss = { picker = null }, onChoose = viewModel::onTime)
        null -> Unit
    }
}

@Composable
private fun PersonChip(id: String?, name: String, viewModel: DashboardViewModel) {
    FilterChip(
        selected = viewModel.draft?.personId == id,
        onClick = { viewModel.onPerson(id) },
        label = { Text(name) },
        modifier = Modifier.testTag(DashboardTags.choosePerson(id)),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.SettingsPage(viewModel: DashboardViewModel, onTurnOn: () -> Unit) {
    val state = viewModel.state ?: return
    var picker by remember { mutableStateOf<QuietPicker?>(null) }
    Panes(
        first = {
            NoticeText(viewModel.notice)
            SwitchRow(
                text = stringResource(R.string.dashboard_notifications),
                checked = state.notificationsOn,
                tag = DashboardTags.NOTIFICATIONS,
                onChange = { if (it) onTurnOn() else viewModel.onTurnOff() },
                note = stringResource(R.string.dashboard_notifications_note),
            )
            if (viewModel.blocked && (state.notificationsOn || viewModel.notice == DashboardNotice.PERMISSION_DENIED)) {
                if (state.notificationsOn) Text(stringResource(R.string.dashboard_blocked))
                AndroidSettingsButton()
            }
            SwitchRow(
                text = stringResource(R.string.dashboard_show_details),
                checked = state.showDetails,
                tag = DashboardTags.DETAILS,
                onChange = viewModel::onShowDetails,
                note = stringResource(R.string.dashboard_show_details_note),
            )
            SwitchRow(
                text = stringResource(R.string.dashboard_quiet_hours),
                checked = state.quietHoursOn,
                tag = DashboardTags.QUIET,
                onChange = viewModel::onQuietHours,
                note = stringResource(R.string.dashboard_quiet_hours_note),
            )
            if (state.quietHoursOn) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picker = QuietPicker.START }, modifier = Modifier.testTag(DashboardTags.QUIET_START)) {
                        Text(stringResource(R.string.dashboard_quiet_from, timeText(minuteOfDay(state.quietStartMinute))))
                    }
                    OutlinedButton(onClick = { picker = QuietPicker.END }, modifier = Modifier.testTag(DashboardTags.QUIET_END)) {
                        Text(stringResource(R.string.dashboard_quiet_to, timeText(minuteOfDay(state.quietEndMinute))))
                    }
                }
            }
            Heading(stringResource(R.string.dashboard_daily_limit))
            Note(stringResource(R.string.dashboard_daily_limit_note))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DAILY_LIMITS.forEach { limit ->
                    FilterChip(
                        selected = state.dailyLimit == limit,
                        onClick = { viewModel.onDailyLimit(limit) },
                        label = { Text(limit.toString()) },
                        modifier = Modifier.testTag(DashboardTags.limit(limit)),
                    )
                }
            }
        },
        second = {
            SwitchRow(
                text = stringResource(R.string.dashboard_birthdays),
                checked = state.birthdaysOn,
                tag = DashboardTags.BIRTHDAYS,
                onChange = viewModel::onBirthdays,
                note = stringResource(R.string.dashboard_birthdays_note),
            )
            if (state.birthdaysOn) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EARLY_DAYS.forEach { days ->
                        FilterChip(
                            selected = state.birthdayEarlyDays == days,
                            onClick = { viewModel.onBirthdayEarly(days) },
                            label = {
                                Text(
                                    if (days == 0) {
                                        stringResource(R.string.dashboard_not_early)
                                    } else {
                                        pluralStringResource(R.plurals.dashboard_days_before, days, days)
                                    },
                                )
                            },
                            modifier = Modifier.testTag(DashboardTags.early(days)),
                        )
                    }
                }
            }
            Heading(stringResource(R.string.dashboard_holidays))
            Note(stringResource(R.string.dashboard_holidays_note))
            HOLIDAY_KINDS.forEach { kind ->
                val lead = pluralStringResource(R.plurals.dashboard_days_before, kind.leadDays, kind.leadDays)
                val date = viewModel.holidayDates[kind]
                SwitchRow(
                    text = stringResource(holidayName(kind)),
                    checked = kind.name in state.holidays,
                    tag = DashboardTags.holiday(kind.name),
                    onChange = { viewModel.onHoliday(kind, it) },
                    note = if (date == null) lead else stringResource(R.string.dashboard_two_parts, dayText(date), lead),
                )
            }
        },
    )
    when (picker) {
        QuietPicker.START ->
            TimeDialog(minuteOfDay(state.quietStartMinute), onDismiss = { picker = null }, onChoose = viewModel::onQuietStart)
        QuietPicker.END ->
            TimeDialog(minuteOfDay(state.quietEndMinute), onDismiss = { picker = null }, onChoose = viewModel::onQuietEnd)
        null -> Unit
    }
}

/** The calendar scrolls, so all of it can be reached on the cover screen held sideways. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: LocalDate, earliest: LocalDate, onDismiss: () -> Unit, onChoose: (LocalDate) -> Unit) {
    // Material's calendar counts days in UTC. A past day is refused when the reminder is saved.
    val shown = maxOf(date, earliest)
    val state = rememberDatePickerState(initialSelectedDateMillis = shown.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { onChoose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    onDismiss()
                },
                modifier = Modifier.testTag(DashboardTags.PICKER_OK),
            ) {
                Text(stringResource(R.string.dashboard_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dashboard_cancel)) } },
    ) {
        DatePicker(state = state, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

/** Typed hours and minutes, which fit every screen; a clock face doesn't fit the cover screen held sideways. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: LocalTime, onDismiss: () -> Unit, onChoose: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(
        initialHour = time.hour,
        initialMinute = time.minute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dashboard_choose_time)) },
        text = { TimeInput(state = state, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(
                onClick = {
                    onChoose(LocalTime.of(state.hour, state.minute))
                    onDismiss()
                },
                modifier = Modifier.testTag(DashboardTags.PICKER_OK),
            ) {
                Text(stringResource(R.string.dashboard_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dashboard_cancel)) } },
    )
}

private val DAILY_LIMITS = listOf(1, 3, 5, 10)
private val EARLY_DAYS = listOf(0, 1, 3, 7)
