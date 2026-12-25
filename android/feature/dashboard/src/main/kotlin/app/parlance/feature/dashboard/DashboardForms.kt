package app.parlance.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.inputs.DateField
import app.parlance.core.designsystem.inputs.TimeField

/** Writing a reminder. The text stays in the ViewModel, never in Android's saved state. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.EditorPage(viewModel: DashboardViewModel) {
    val draft = viewModel.draft ?: return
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
                DateField(
                    draft.date, viewModel::onDate, Modifier.testTag(DashboardTags.DATE),
                    earliest = viewModel.today, confirmTag = DashboardTags.PICKER_OK,
                )
                TimeField(
                    draft.time, viewModel::onTime, Modifier.testTag(DashboardTags.TIME),
                    confirmTag = DashboardTags.PICKER_OK,
                )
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
                text = stringResource(R.string.dashboard_show_on_home),
                checked = state.showOnHome,
                tag = DashboardTags.ON_HOME,
                onChange = viewModel::onShowOnHome,
                note = stringResource(R.string.dashboard_show_on_home_note),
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
                    TimeField(
                        minuteOfDay(state.quietStartMinute), viewModel::onQuietStart,
                        Modifier.testTag(DashboardTags.QUIET_START),
                        label = stringResource(R.string.dashboard_quiet_from), confirmTag = DashboardTags.PICKER_OK,
                    )
                    TimeField(
                        minuteOfDay(state.quietEndMinute), viewModel::onQuietEnd,
                        Modifier.testTag(DashboardTags.QUIET_END),
                        label = stringResource(R.string.dashboard_quiet_to), confirmTag = DashboardTags.PICKER_OK,
                    )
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
}

private val DAILY_LIMITS = listOf(1, 3, 5, 10)
private val EARLY_DAYS = listOf(0, 1, 3, 7)
