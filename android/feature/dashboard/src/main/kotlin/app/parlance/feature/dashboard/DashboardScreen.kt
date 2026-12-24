package app.parlance.feature.dashboard

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Test tags for the dashboard. */
internal object DashboardTags {
    const val BACK = "dashboard_back"
    const val SETTINGS = "dashboard_settings"
    const val ADD = "dashboard_add"
    const val TURN_ON = "dashboard_turn_on"
    const val OPEN_ANDROID_SETTINGS = "dashboard_open_android_settings"
    const val NOTICE = "dashboard_notice"
    const val DELETE_CONFIRM = "dashboard_delete_confirm"
    const val TEXT = "dashboard_text"
    const val DATE = "dashboard_date"
    const val TIME = "dashboard_time"
    const val PICKER_OK = "dashboard_picker_ok"
    const val SAVE = "dashboard_save"
    const val NOTIFICATIONS = "dashboard_notifications"
    const val DETAILS = "dashboard_details"
    const val QUIET = "dashboard_quiet"
    const val QUIET_START = "dashboard_quiet_start"
    const val QUIET_END = "dashboard_quiet_end"
    const val BIRTHDAYS = "dashboard_birthdays"

    fun upcoming(key: String): String = "dashboard_upcoming_$key"

    fun reminder(id: String): String = "dashboard_reminder_$id"

    fun turn(id: String): String = "dashboard_turn_$id"

    fun snooze(id: String): String = "dashboard_snooze_$id"

    fun snoozeFor(step: SnoozeStep): String = "dashboard_snooze_for_${step.name}"

    fun delete(id: String): String = "dashboard_delete_$id"

    fun person(id: String): String = "dashboard_person_$id"

    fun addFor(id: String): String = "dashboard_add_for_$id"

    fun notify(id: String): String = "dashboard_notify_$id"

    fun choosePerson(id: String?): String = "dashboard_choose_$id"

    fun limit(limit: Int): String = "dashboard_limit_$limit"

    fun early(days: Int): String = "dashboard_early_$days"

    fun holiday(name: String): String = "dashboard_holiday_$name"
}

/**
 * The dashboard: what's coming up, the owner's reminders, and the people he talks to with what's
 * next for each. One column on the Galaxy Z Fold8's cover screen; two panes from 600 dp.
 */
@Composable
fun DashboardScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    DashboardContent(onBack = onBack, viewModel = hiltViewModel(), modifier = modifier)
}

@Composable
internal fun DashboardContent(onBack: () -> Unit, viewModel: DashboardViewModel, modifier: Modifier = Modifier) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.onTurnOn() else viewModel.onPermissionDenied()
    }
    // Android asks for the notification permission here and nowhere else.
    val turnOn: () -> Unit = {
        if (viewModel.blocked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.onTurnOn()
        }
    }
    BackHandler(enabled = viewModel.page != DashboardPage.HOME) { viewModel.onBack() }

    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(viewModel, onBack = { if (!viewModel.onBack()) onBack() })
        when {
            !viewModel.loaded -> Unit
            viewModel.state == null -> Text(
                text = stringResource(R.string.dashboard_unreadable),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(16.dp).testTag(DashboardTags.NOTICE),
            )
            else -> when (viewModel.page) {
                DashboardPage.HOME -> HomePage(viewModel, turnOn)
                DashboardPage.EDITOR -> EditorPage(viewModel)
                DashboardPage.SETTINGS -> SettingsPage(viewModel, turnOn)
            }
        }
    }
    viewModel.deleting?.let { DeleteDialog(viewModel) }
}

@Composable
private fun TopBar(viewModel: DashboardViewModel, onBack: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.testTag(DashboardTags.BACK)) {
            Icon(painterResource(R.drawable.dashboard_ic_back), contentDescription = stringResource(R.string.dashboard_back))
        }
        Text(
            text = stringResource(
                when (viewModel.page) {
                    DashboardPage.HOME -> R.string.dashboard_title
                    DashboardPage.EDITOR ->
                        if (viewModel.draft?.id == null) R.string.dashboard_new_reminder else R.string.dashboard_edit_reminder
                    DashboardPage.SETTINGS -> R.string.dashboard_settings_title
                },
            ),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (viewModel.page == DashboardPage.HOME && viewModel.state != null) {
            TextButton(onClick = viewModel::onOpenSettings, modifier = Modifier.testTag(DashboardTags.SETTINGS)) {
                Text(stringResource(R.string.dashboard_settings))
            }
        }
    }
}

/** Two parts that sit side by side from 600 dp. */
@Composable
internal fun ColumnScope.Panes(first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) {
    AdaptivePanes(
        first = { Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = first) },
        second = { Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = second) },
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        spacing = 24.dp,
    )
}

@Composable
internal fun Heading(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@Composable
internal fun Note(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun NoticeText(notice: DashboardNotice?) {
    if (notice == null) return
    Text(
        text = stringResource(
            when (notice) {
                DashboardNotice.NOT_SAVED -> R.string.dashboard_not_saved
                DashboardNotice.PAST_TIME -> R.string.dashboard_past_time
                DashboardNotice.TOO_MANY -> R.string.dashboard_too_many
                DashboardNotice.PERMISSION_DENIED -> R.string.dashboard_permission_denied
            },
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag(DashboardTags.NOTICE).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** A switch whose whole row is the control. */
@Composable
internal fun SwitchRow(text: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit, note: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag(tag)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Note(note)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

// Home

@Composable
private fun ColumnScope.HomePage(viewModel: DashboardViewModel, onTurnOn: () -> Unit) {
    Panes(
        first = {
            NoticeText(viewModel.notice)
            NotificationsCard(viewModel, onTurnOn)
            ComingUp(viewModel)
            Reminders(viewModel)
        },
        second = { People(viewModel) },
    )
}

/** Shows only while notifications can't come: off here, or blocked by Android. */
@Composable
private fun NotificationsCard(viewModel: DashboardViewModel, onTurnOn: () -> Unit) {
    val on = viewModel.state?.notificationsOn == true
    if (on && !viewModel.blocked) return
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(if (on) R.string.dashboard_blocked else R.string.dashboard_off),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (on || viewModel.notice == DashboardNotice.PERMISSION_DENIED) AndroidSettingsButton()
            if (!on) {
                Button(onClick = onTurnOn, modifier = Modifier.testTag(DashboardTags.TURN_ON)) {
                    Text(stringResource(R.string.dashboard_turn_on))
                }
            }
        }
    }
}

@Composable
internal fun AndroidSettingsButton() {
    val context = LocalContext.current
    OutlinedButton(
        onClick = { openNotificationSettings(context) },
        modifier = Modifier.testTag(DashboardTags.OPEN_ANDROID_SETTINGS),
    ) {
        Text(stringResource(R.string.dashboard_open_android_settings))
    }
}

private fun openNotificationSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    } catch (missing: ActivityNotFoundException) {
        // Every phone with Android 10 or later has this screen.
    }
}

@Composable
private fun ComingUp(viewModel: DashboardViewModel) {
    Heading(stringResource(R.string.dashboard_coming_up))
    if (!viewModel.peopleReadable) Text(stringResource(R.string.dashboard_people_unreadable), style = MaterialTheme.typography.bodyMedium)
    if (viewModel.lists.upcoming.isEmpty() && viewModel.peopleReadable) {
        Text(
            text = stringResource(R.string.dashboard_coming_up_empty, DashboardLists.UPCOMING_DAYS),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    for (item in viewModel.lists.upcoming) {
        val name = item.personName.orEmpty()
        val title = when {
            item.holiday != null -> stringResource(holidayName(item.holiday))
            item.eventText != null -> item.eventText
            else -> stringResource(R.string.dashboard_birthday_of, name)
        }
        OutlinedCard(modifier = Modifier.fillMaxWidth().testTag(DashboardTags.upcoming(item.key))) {
            Column(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
                if (item.eventText != null) Text(text = name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = stringResource(
                        R.string.dashboard_two_parts,
                        daysAway(LocalResources.current, item.day, viewModel.today),
                        dayText(item.day),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { viewModel.onAddFor(item) }) { Text(stringResource(R.string.dashboard_add)) }
            }
        }
    }
}

@Composable
private fun Reminders(viewModel: DashboardViewModel) {
    Heading(stringResource(R.string.dashboard_reminders))
    if (viewModel.lists.reminders.isEmpty()) {
        Text(stringResource(R.string.dashboard_reminders_empty), style = MaterialTheme.typography.bodyMedium)
    }
    Button(onClick = { viewModel.onAdd() }, modifier = Modifier.testTag(DashboardTags.ADD)) {
        Text(stringResource(R.string.dashboard_add))
    }
    viewModel.lists.reminders.forEach { ReminderCard(it, viewModel) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderCard(item: ReminderItem, viewModel: DashboardViewModel) {
    val on = item.status != ReminderStatus.OFF && item.status != ReminderStatus.PAST
    OutlinedCard(modifier = Modifier.fillMaxWidth().testTag(DashboardTags.reminder(item.id))) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp)) {
            SwitchRow(
                text = item.text,
                checked = on,
                tag = DashboardTags.turn(item.id),
                onChange = { viewModel.onTurnReminder(item.id, it) },
            )
            val about = if (item.personMissing) stringResource(R.string.dashboard_person_missing) else item.personName
            if (about != null) Text(text = about, style = MaterialTheme.typography.bodyMedium)
            val time = whenText(item.at)
            Text(
                text = when (item.status) {
                    ReminderStatus.ON -> time
                    ReminderStatus.SNOOZED -> stringResource(R.string.dashboard_snoozed_until, time)
                    ReminderStatus.WAITING -> stringResource(R.string.dashboard_waiting)
                    ReminderStatus.OFF -> stringResource(R.string.dashboard_two_parts, stringResource(R.string.dashboard_reminder_off), time)
                    ReminderStatus.PAST -> stringResource(R.string.dashboard_two_parts, stringResource(R.string.dashboard_reminder_past), time)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow {
                TextButton(onClick = { viewModel.onEdit(item.id) }) { Text(stringResource(R.string.dashboard_edit)) }
                Box {
                    var open by remember { mutableStateOf(false) }
                    TextButton(onClick = { open = true }, modifier = Modifier.testTag(DashboardTags.snooze(item.id))) {
                        Text(stringResource(R.string.dashboard_snooze))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        SnoozeStep.entries.forEach { step ->
                            DropdownMenuItem(
                                text = { Text(stringResource(step.label())) },
                                onClick = {
                                    open = false
                                    viewModel.onSnooze(item.id, step)
                                },
                                modifier = Modifier.testTag(DashboardTags.snoozeFor(step)),
                            )
                        }
                    }
                }
                TextButton(onClick = { viewModel.onAskDelete(item.id) }, modifier = Modifier.testTag(DashboardTags.delete(item.id))) {
                    Text(stringResource(R.string.dashboard_delete))
                }
            }
        }
    }
}

private fun SnoozeStep.label(): Int = when (this) {
    SnoozeStep.HOUR -> R.string.dashboard_snooze_hour
    SnoozeStep.DAY -> R.string.dashboard_snooze_day
    SnoozeStep.WEEK -> R.string.dashboard_snooze_week
}

@Composable
private fun People(viewModel: DashboardViewModel) {
    Heading(stringResource(R.string.dashboard_people))
    if (viewModel.lists.people.isEmpty()) {
        Text(
            text = stringResource(if (viewModel.peopleReadable) R.string.dashboard_people_empty else R.string.dashboard_people_unreadable),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    viewModel.lists.people.forEach { person ->
        OutlinedCard(modifier = Modifier.fillMaxWidth().testTag(DashboardTags.person(person.id))) {
            Column(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp)) {
                Text(text = person.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = when {
                        person.nextAt == null -> stringResource(R.string.dashboard_nothing_next)
                        person.nextText == null ->
                            stringResource(R.string.dashboard_next, stringResource(R.string.dashboard_birthday), dayText(person.nextAt.toLocalDate()))
                        else -> stringResource(R.string.dashboard_next, person.nextText, whenText(person.nextAt))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (person.birthdayUnclear) Note(stringResource(R.string.dashboard_birthday_unclear))
                SwitchRow(
                    text = stringResource(R.string.dashboard_notify_person),
                    checked = !person.muted,
                    tag = DashboardTags.notify(person.id),
                    onChange = { viewModel.onMutePerson(person.id, muted = !it) },
                )
                TextButton(onClick = { viewModel.onAdd(person.id) }, modifier = Modifier.testTag(DashboardTags.addFor(person.id))) {
                    Text(stringResource(R.string.dashboard_add))
                }
            }
        }
    }
}

@Composable
private fun DeleteDialog(viewModel: DashboardViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::onDismissDelete,
        title = { Text(stringResource(R.string.dashboard_delete_title)) },
        text = { Text(stringResource(R.string.dashboard_delete_text)) },
        confirmButton = {
            TextButton(onClick = viewModel::onConfirmDelete, modifier = Modifier.testTag(DashboardTags.DELETE_CONFIRM)) {
                Text(text = stringResource(R.string.dashboard_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::onDismissDelete) { Text(stringResource(R.string.dashboard_cancel)) }
        },
    )
}

// Dates and times in the phone's own format, 12 or 24 hours as it's set.

@Composable
internal fun whenText(at: LocalDateTime): String = formatted(
    at,
    DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL,
)

@Composable
internal fun dayText(day: LocalDate): String =
    formatted(day.atTime(12, 0), DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)

@Composable
internal fun timeText(time: LocalTime): String = formatted(LocalDate.now().atTime(time), DateUtils.FORMAT_SHOW_TIME)

@Composable
private fun formatted(at: LocalDateTime, flags: Int): String =
    DateUtils.formatDateTime(LocalContext.current, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), flags)
