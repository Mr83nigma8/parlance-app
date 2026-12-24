package app.parlance.feature.planfinder

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.timeparse.PlanCategory
import app.parlance.core.timeparse.TimePrecision
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Test tags for Plan finder UI tests. */
internal object PlanFinderTags {
    const val BACK = "plan_finder_back"
    const val NOTICE = "plan_finder_notice"
    const val MESSAGE_INPUT = "plan_finder_message_input"
    const val PASTE_BUTTON = "plan_finder_paste"
    const val CLEAR_BUTTON = "plan_finder_clear"
    const val HIGHLIGHT_PREVIEW = "plan_finder_highlight_preview"
    const val AMBIGUOUS_BOX = "plan_finder_ambiguous_box"
    const val TITLE_INPUT = "plan_finder_title_input"
    const val DATE_INPUT = "plan_finder_date_input"
    const val ALL_DAY_SWITCH = "plan_finder_all_day_switch"
    const val START_INPUT = "plan_finder_start_input"
    const val END_INPUT = "plan_finder_end_input"
    const val PLACE_INPUT = "plan_finder_place_input"
    const val PAST_WARNING = "plan_finder_past_warning"
    const val MOVE_UPCOMING = "plan_finder_move_upcoming"
    const val DST_NOTICE = "plan_finder_dst_notice"
    const val VALIDATION_ERROR = "plan_finder_validation_error"
    const val ADD_TO_CALENDAR = "plan_finder_add_to_calendar"
    const val PRIVACY_NOTE = "plan_finder_privacy_note"

    fun mentionCard(index: Int): String = "plan_finder_mention_$index"
    fun dateChoiceChip(index: Int): String = "plan_finder_date_choice_$index"
}

/**
 * Plan finder screen (issue #168): finds times and meetup plans in a pasted message with
 * `:core:timeparse`, lets the owner review and edit details (including ambiguous two-date phrases,
 * DST changes, and past times), and opens Android's calendar insert intent with no permissions.
 *
 * One column on the Galaxy Z Fold8's cover screen; two side-by-side panes from 600 dp.
 */
@Composable
fun PlanFinderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel: PlanFinderViewModel = hiltViewModel()
    PlanFinderContent(
        onBack = {
            viewModel.clear()
            onBack()
        },
        viewModel = viewModel,
        onLaunchCalendarIntent = { intent ->
            context.startActivity(intent)
        },
        modifier = modifier,
    )
}

@Composable
internal fun PlanFinderContent(
    onBack: () -> Unit,
    viewModel: PlanFinderViewModel,
    onLaunchCalendarIntent: (Intent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val pasteFromClipboard: () -> Unit = {
        val manager = context.getSystemService(ClipboardManager::class.java)
        val clip = try {
            manager?.primaryClip
        } catch (_: SecurityException) {
            null
        }
        val pasted = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        } else {
            ""
        }
        if (pasted.isBlank()) {
            viewModel.onClipboardEmpty()
        } else {
            viewModel.onMessageTextChange(pasted)
        }
    }

    val openCalendar: () -> Unit = {
        val valid = viewModel.resolution as? DraftResolution.Valid
        if (valid != null) {
            val intent = PlanFinderLogic.buildCalendarInsertIntent(valid.event)
            try {
                onLaunchCalendarIntent(intent)
                viewModel.onCalendarOpened()
            } catch (_: ActivityNotFoundException) {
                viewModel.onNoCalendarApp()
            } catch (_: SecurityException) {
                viewModel.onNoCalendarApp()
            } catch (_: LinkageError) {
                viewModel.onNoCalendarApp()
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            PlanFinderTopBar(onBack = onBack)
            AdaptivePanes(
                first = {
                    PasteAndMatchesPane(
                        viewModel = viewModel,
                        onPasteClick = pasteFromClipboard,
                    )
                },
                second = {
                    EventCheckPane(
                        viewModel = viewModel,
                        onAddToCalendar = openCalendar,
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                onePaneModifier = Modifier.widthIn(max = MaxContentWidth),
                contentPadding = PaddingValues(16.dp),
                spacing = 16.dp,
            )
        }
    }
}

@Composable
private fun PlanFinderTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag(PlanFinderTags.BACK),
        ) {
            Icon(
                painter = painterResource(R.drawable.plan_finder_ic_back),
                contentDescription = stringResource(R.string.plan_finder_back),
            )
        }
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = stringResource(R.string.plan_finder_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.plan_finder_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PasteAndMatchesPane(
    viewModel: PlanFinderViewModel,
    onPasteClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        viewModel.notice?.let { notice ->
            PlanFinderNoticeCard(notice = notice, onDismiss = viewModel::dismissNotice)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.plan_finder_paste_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                OutlinedTextField(
                    value = viewModel.messageText,
                    onValueChange = viewModel::onMessageTextChange,
                    placeholder = { Text(stringResource(R.string.plan_finder_paste_hint)) },
                    minLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(PlanFinderTags.MESSAGE_INPUT),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onPasteClick,
                        modifier = Modifier.testTag(PlanFinderTags.PASTE_BUTTON),
                    ) {
                        Text(stringResource(R.string.plan_finder_paste_button))
                    }
                    if (viewModel.messageText.isNotEmpty()) {
                        OutlinedButton(
                            onClick = viewModel::clear,
                            modifier = Modifier.testTag(PlanFinderTags.CLEAR_BUTTON),
                        ) {
                            Text(stringResource(R.string.plan_finder_clear_button))
                        }
                    }
                }

                if (viewModel.items.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.plan_finder_highlight_heading),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    val highlightBg = MaterialTheme.colorScheme.primaryContainer
                    val highlightFg = MaterialTheme.colorScheme.onPrimaryContainer
                    val highlighted = buildAnnotatedString {
                        append(viewModel.messageText)
                        for (item in viewModel.items) {
                            val s = item.mention.span.start.coerceIn(0, viewModel.messageText.length)
                            val e = item.mention.span.endExclusive.coerceIn(s, viewModel.messageText.length)
                            if (e > s) {
                                addStyle(
                                    SpanStyle(
                                        background = highlightBg,
                                        color = highlightFg,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    s,
                                    e,
                                )
                            }
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(PlanFinderTags.HIGHLIGHT_PREVIEW),
                    ) {
                        Text(
                            text = highlighted,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }

        if (viewModel.messageText.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.plan_finder_found_heading, viewModel.items.size),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (viewModel.items.isEmpty()) {
                        Text(
                            text = stringResource(R.string.plan_finder_none_found),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        viewModel.items.forEach { item ->
                            val selected = item.index == viewModel.selectedIndex
                            Card(
                                onClick = { viewModel.selectItem(item.index) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(PlanFinderTags.mentionCard(item.index)),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selected) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                ),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    val titleLine = if (item.category != null) {
                                        "\"${item.matchedPhrase}\" · ${categoryLabel(item.category)}"
                                    } else {
                                        "\"${item.matchedPhrase}\""
                                    }
                                    Text(text = titleLine, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = formatMentionSummary(item),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventCheckPane(
    viewModel: PlanFinderViewModel,
    onAddToCalendar: () -> Unit,
) {
    val selected = viewModel.selectedItem
    val draft = viewModel.draft
    val resolution = viewModel.resolution

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.plan_finder_check_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )

                if (selected == null) {
                    Text(
                        text = stringResource(R.string.plan_finder_check_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (selected.dateChoices.size >= 2) {
                        OutlinedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(PlanFinderTags.AMBIGUOUS_BOX),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.plan_finder_ambiguous_heading),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    selected.dateChoices.forEachIndexed { idx, choice ->
                                        val selectedDate = PlanFinderLogic.parseLocalDate(draft.dateText)
                                        FilterChip(
                                            selected = selectedDate == choice.date,
                                            onClick = { viewModel.chooseAmbiguousDate(choice.date) },
                                            label = { Text(dateChoiceLabel(choice)) },
                                            modifier = Modifier.testTag(PlanFinderTags.dateChoiceChip(idx)),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = viewModel::onTitleChange,
                        label = { Text(stringResource(R.string.plan_finder_field_title)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(PlanFinderTags.TITLE_INPUT),
                    )
                    OutlinedTextField(
                        value = draft.dateText,
                        onValueChange = viewModel::onDateChange,
                        label = { Text(stringResource(R.string.plan_finder_field_date)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(PlanFinderTags.DATE_INPUT),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.plan_finder_field_all_day),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(
                            checked = draft.allDay,
                            onCheckedChange = viewModel::onAllDayChange,
                            modifier = Modifier.testTag(PlanFinderTags.ALL_DAY_SWITCH),
                        )
                    }

                    if (!draft.allDay) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draft.startTimeText,
                                onValueChange = viewModel::onStartTimeChange,
                                label = { Text(stringResource(R.string.plan_finder_field_start)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(PlanFinderTags.START_INPUT),
                            )
                            OutlinedTextField(
                                value = draft.endTimeText,
                                onValueChange = viewModel::onEndTimeChange,
                                label = { Text(stringResource(R.string.plan_finder_field_end)) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(PlanFinderTags.END_INPUT),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = draft.place,
                        onValueChange = viewModel::onPlaceChange,
                        label = { Text(stringResource(R.string.plan_finder_field_place)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(PlanFinderTags.PLACE_INPUT),
                    )

                    when (resolution) {
                        is DraftResolution.Invalid -> {
                            Text(
                                text = validationErrorText(resolution.error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag(PlanFinderTags.VALIDATION_ERROR),
                            )
                        }

                        is DraftResolution.Valid -> {
                            val event = resolution.event
                            event.dstNotice?.let { dst ->
                                val dstText = when (dst) {
                                    DstNotice.SPRING_FORWARD_GAP -> stringResource(
                                        R.string.plan_finder_dst_spring,
                                        formatClock(event.start),
                                        event.start.zone.id,
                                    )

                                    DstNotice.FALL_BACK_OVERLAP -> stringResource(
                                        R.string.plan_finder_dst_fall,
                                        event.start.zone.id,
                                    )
                                }
                                Text(
                                    text = dstText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag(PlanFinderTags.DST_NOTICE),
                                )
                            }

                            if (event.isInPast) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.plan_finder_past_warning),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag(PlanFinderTags.PAST_WARNING),
                                    )
                                    TextButton(
                                        onClick = viewModel::movePastEventForward,
                                        modifier = Modifier.testTag(PlanFinderTags.MOVE_UPCOMING),
                                    ) {
                                        Text(stringResource(R.string.plan_finder_move_upcoming))
                                    }
                                }
                            }
                        }

                        null -> Unit
                    }

                    HorizontalDivider()
                    Button(
                        onClick = onAddToCalendar,
                        enabled = resolution is DraftResolution.Valid,
                        modifier = Modifier.testTag(PlanFinderTags.ADD_TO_CALENDAR),
                    ) {
                        Text(stringResource(R.string.plan_finder_add_to_calendar))
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Text(
                text = stringResource(R.string.plan_finder_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(16.dp)
                    .testTag(PlanFinderTags.PRIVACY_NOTE),
            )
        }
    }
}

@Composable
private fun PlanFinderNoticeCard(
    notice: PlanFinderNotice,
    onDismiss: () -> Unit,
) {
    val msgRes = when (notice) {
        PlanFinderNotice.OPENED_CALENDAR -> R.string.plan_finder_notice_opened
        PlanFinderNotice.NO_CALENDAR_APP -> R.string.plan_finder_notice_no_calendar
        PlanFinderNotice.CLIPBOARD_EMPTY -> R.string.plan_finder_notice_clipboard_empty
    }
    val isError = notice == PlanFinderNotice.NO_CALENDAR_APP
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(
            containerColor = if (isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(msgRes),
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag(PlanFinderTags.NOTICE),
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.plan_finder_notice_dismiss))
            }
        }
    }
}

@Composable
private fun categoryLabel(category: PlanCategory): String = when (category) {
    PlanCategory.COFFEE -> stringResource(R.string.plan_finder_cat_coffee)
    PlanCategory.DRINKS -> stringResource(R.string.plan_finder_cat_drinks)
    PlanCategory.DINNER -> stringResource(R.string.plan_finder_cat_dinner)
    PlanCategory.MOVIE -> stringResource(R.string.plan_finder_cat_movie)
    PlanCategory.WALK -> stringResource(R.string.plan_finder_cat_walk)
    PlanCategory.OTHER -> stringResource(R.string.plan_finder_cat_other)
}

@Composable
private fun dateChoiceLabel(choice: DateChoice): String {
    val formatted = formatFullDate(choice.date)
    return when (choice.labelKind) {
        DateChoiceKind.MONTH_DAY -> stringResource(R.string.plan_finder_choice_month_day, formatted)
        DateChoiceKind.DAY_MONTH -> stringResource(R.string.plan_finder_choice_day_month, formatted)
        DateChoiceKind.THIS_WEEK -> stringResource(R.string.plan_finder_choice_this_week, formatted)
        DateChoiceKind.NEXT_WEEK -> stringResource(R.string.plan_finder_choice_next_week, formatted)
    }
}

@Composable
private fun formatMentionSummary(item: DetectedPlanItem): String {
    val dateStr = formatFullDate(item.mention.start.toLocalDate())
    if (item.mention.precision == TimePrecision.DAY) {
        return "$dateStr · ${stringResource(R.string.plan_finder_all_day_label)}"
    }
    val endZoned = if (item.mention.end.isAfter(item.mention.start)) {
        item.mention.end
    } else {
        item.mention.start.plusHours(1)
    }
    return stringResource(
        R.string.plan_finder_time_range,
        dateStr,
        formatClock(item.mention.start),
        formatClock(endZoned),
    )
}

@Composable
private fun validationErrorText(error: DraftValidationError): String = when (error) {
    DraftValidationError.MISSING_TITLE -> stringResource(R.string.plan_finder_err_title)
    DraftValidationError.INVALID_DATE -> stringResource(R.string.plan_finder_err_date)
    DraftValidationError.INVALID_START_TIME -> stringResource(R.string.plan_finder_err_start)
    DraftValidationError.INVALID_END_TIME -> stringResource(R.string.plan_finder_err_end)
    DraftValidationError.END_BEFORE_START -> stringResource(R.string.plan_finder_err_end_before)
}

private fun formatFullDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()))

private fun formatClock(zoned: ZonedDateTime): String =
    zoned.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
