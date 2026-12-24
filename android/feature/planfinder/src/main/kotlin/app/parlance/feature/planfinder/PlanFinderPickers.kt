package app.parlance.feature.planfinder

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Formats a calendar date in the phone's current language/locale (medium style, e.g. Dec 25, 2026
 * in US English or 25 déc. 2026 in French).
 */
internal fun formatLocalizedDate(
    date: LocalDate,
    locale: Locale = Locale.getDefault(),
): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))

/** Formats a full calendar date (weekday, month, day, year) in the phone's current language/locale. */
internal fun formatLocalizedFullDate(
    date: LocalDate,
    locale: Locale = Locale.getDefault(),
): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))

/**
 * Formats a clock time following both the phone's language/locale and its 12-hour or 24-hour
 * clock setting.
 */
internal fun formatLocalizedTime(
    time: LocalTime,
    is24Hour: Boolean,
    locale: Locale = Locale.getDefault(),
): String {
    val skeleton = if (is24Hour) "Hm" else "hm"
    val bestPattern = runCatching { DateFormat.getBestDateTimePattern(locale, skeleton) }
        .getOrNull()
        .takeUnless { it.isNullOrBlank() }
    val fallback = if (is24Hour) "HH:mm" else "h:mm a"
    val formatter = runCatching {
        DateTimeFormatter.ofPattern(bestPattern ?: fallback, locale)
    }.getOrElse {
        DateTimeFormatter.ofPattern(fallback, locale)
    }
    return time.format(formatter)
}

internal fun formatLocalizedTime(
    zoned: ZonedDateTime,
    is24Hour: Boolean,
    locale: Locale = Locale.getDefault(),
): String = formatLocalizedTime(zoned.toLocalTime(), is24Hour = is24Hour, locale = locale)

/**
 * Tappable field showing a formatted date or time value and opening a Material 3 picker.
 * Keeps `testTag` on the card itself so semantics stay unsplit and reliably clickable.
 */
@Composable
internal fun PickerValueField(
    label: String,
    value: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        onClick = onClick,
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

/**
 * Material 3 date picker dialog kept local to `:feature:planfinder`.
 * Uses UTC midnight millis so the highlighted day matches [initialDate] in every time zone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanDatePickerDialog(
    initialDate: LocalDate,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = PlanFinderLogic.allDayUtcStartMillis(initialDate),
        initialDisplayMode = DisplayMode.Picker,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = pickerState.selectedDateMillis
                    val picked = if (millis != null) {
                        PlanFinderLogic.utcPickerMillisToLocalDate(millis)
                    } else {
                        initialDate
                    }
                    onConfirm(picked)
                },
                modifier = Modifier.testTag(PlanFinderTags.DATE_PICKER_CONFIRM),
            ) {
                Text(stringResource(R.string.plan_finder_picker_ok))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(PlanFinderTags.DATE_PICKER_DISMISS),
            ) {
                Text(stringResource(R.string.plan_finder_picker_cancel))
            }
        },
        modifier = Modifier.testTag(PlanFinderTags.DATE_PICKER_DIALOG),
    ) {
        DatePicker(
            state = pickerState,
            modifier = Modifier.verticalScroll(rememberScrollState()),
            showModeToggle = false,
        )
    }
}

/**
 * Material 3 time picker dialog kept local to `:feature:planfinder`.
 * Respects [is24Hour] from `DateFormat.is24HourFormat(context)` and scrolls cleanly on sideways
 * cover screens (`h475dp`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanTimePickerDialog(
    title: String,
    initialTime: LocalTime,
    is24Hour: Boolean,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val pickerState = rememberTimePickerState(
        initialHour = initialTime.hour,
        initialMinute = initialTime.minute,
        is24Hour = is24Hour,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(PlanFinderTags.TIME_PICKER_DIALOG),
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TimePicker(state = pickerState)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(LocalTime.of(pickerState.hour, pickerState.minute)) },
                modifier = Modifier.testTag(PlanFinderTags.TIME_PICKER_CONFIRM),
            ) {
                Text(stringResource(R.string.plan_finder_picker_ok))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(PlanFinderTags.TIME_PICKER_DISMISS),
            ) {
                Text(stringResource(R.string.plan_finder_picker_cancel))
            }
        },
    )
}
