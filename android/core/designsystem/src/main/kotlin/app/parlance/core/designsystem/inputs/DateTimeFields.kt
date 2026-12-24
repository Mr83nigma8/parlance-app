package app.parlance.core.designsystem.inputs

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
private fun currentLocale(): java.util.Locale =
    LocalConfiguration.current.locales.takeUnless { it.isEmpty }?.get(0)
        ?: androidx.compose.ui.platform.LocalLocale.current.platformLocale

/** Formatting is local. Stored dates and the calendar's UTC day numbers are separate. */
@Composable
fun dateLabel(value: LocalDate): String =
    value.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale()))

@Composable
fun timeLabel(value: LocalTime): String {
    val locale = currentLocale()
    val skeleton = if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hm"
    return value.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale))
}

@Composable
fun dateTimeLabel(value: LocalDateTime): String = dateLabel(value.toLocalDate()) + " · " + timeLabel(value.toLocalTime())

internal fun LocalDate.calendarMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
internal fun calendarDay(millis: Long) = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()

internal fun LocalDate.clampedTo(earliest: LocalDate?, latest: LocalDate?): LocalDate = when {
    earliest != null && latest != null && earliest > latest -> this
    earliest != null && this < earliest -> earliest
    latest != null && this > latest -> latest
    else -> this
}

/** The caller retains the last confirmed value if a fold destroys the dialog. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    value: LocalDate?,
    onChoose: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.input_date),
    onClear: (() -> Unit)? = null,
    initial: LocalDate = value ?: LocalDate.now(),
    earliest: LocalDate? = null,
    latest: LocalDate? = null,
    confirmTag: String = "picker_ok",
) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, modifier) {
        Text(if (value == null) label else label + " · " + dateLabel(value))
    }
    if (!open) return
    val limits = remember(earliest, latest) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val day = calendarDay(utcTimeMillis)
                return (earliest == null || day >= earliest) && (latest == null || day <= latest)
            }
        }
    }
    val shown = initial.clampedTo(earliest, latest)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = shown.calendarMillis(),
        yearRange = minOf(1900, shown.year)..maxOf(2100, shown.year),
        selectableDates = limits,
    )
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            val selected = state.selectedDateMillis
            TextButton(
                enabled = selected != null && limits.isSelectableDate(selected),
                modifier = Modifier.testTag(confirmTag),
                onClick = {
                    open = false
                    if (selected != null) onChoose(calendarDay(selected))
                },
            ) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            // The dialog stacks what's in this slot, so side by side needs a row, or Cancel covers Clear.
            Row {
                if (onClear != null && value != null) {
                    TextButton({ open = false; onClear() }, Modifier.testTag("picker_clear")) { Text(stringResource(R.string.input_clear)) }
                }
                Cancel { open = false }
            }
        },
    ) {
        DatePicker(state, modifier = Modifier.verticalScroll(rememberScrollState()), showModeToggle = false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(
    value: LocalTime,
    onChoose: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.input_time),
    confirmTag: String = "picker_ok",
    empty: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, modifier) { Text(if (empty) label else label + " · " + timeLabel(value)) }
    if (!open) return
    val state = rememberTimePickerState(value.hour, value.minute, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(label) },
        text = {
            TimePicker(
                state = state,
                modifier = Modifier.verticalScroll(rememberScrollState()),
                layoutType = TimePickerLayoutType.Vertical,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    open = false
                    onChoose(LocalTime.of(state.hour, state.minute))
                },
                modifier = Modifier.testTag(confirmTag),
            ) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { Cancel { open = false } },
    )
}

@Composable
private fun Cancel(onClick: () -> Unit) {
    TextButton(onClick, Modifier.testTag("picker_cancel")) { Text(stringResource(android.R.string.cancel)) }
}

/** Keep wall time unchanged when choosing a date. The feature validates it in its own zone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DateTimeFields(
    value: LocalDateTime?,
    onChoose: (LocalDateTime) -> Unit,
    tag: String,
    latest: LocalDate? = null,
) {
    val initial = remember(value, latest) {
        value ?: LocalDateTime.now().withSecond(0).withNano(0).let { now ->
            now.toLocalDate().clampedTo(null, latest).atTime(now.toLocalTime())
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateField(
            value?.toLocalDate(), { onChoose(it.atTime(initial.toLocalTime())) },
            Modifier.testTag(tag + "_date"), initial = initial.toLocalDate(), latest = latest,
        )
        TimeField(
            initial.toLocalTime(), { onChoose(initial.toLocalDate().atTime(it)) },
            Modifier.testTag(tag + "_time"), empty = value == null,
        )
    }
}
