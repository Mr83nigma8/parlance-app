package app.parlance.feature.planfinder

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.feature.planfinder.di.PlanFinderClock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Plan finder screen tests at Galaxy Z Fold8 cover, cover sideways, and inner sizes on Android 17
 * (Robolectric) covering Material 3 date/time pickers, `initialText`, and `onAddReminder`.
 * TEST DATA throughout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PlanFinderScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val ny = ZoneId.of("America/New_York")
    private val clock = object : PlanFinderClock {
        override fun now(): ZonedDateTime = ZonedDateTime.of(2026, 12, 23, 14, 0, 0, 0, ny)
    }

    private lateinit var viewModel: PlanFinderViewModel
    private var launchedIntent: Intent? = null
    private var throwNoCalendarApp = false
    private var reminderTitle: String? = null
    private var reminderStartMillis: Long? = null

    @Before
    fun setUp() {
        viewModel = PlanFinderViewModel(clock)
        launchedIntent = null
        throwNoCalendarApp = false
        reminderTitle = null
        reminderStartMillis = null
    }

    private fun show(initialText: String? = null) {
        composeRule.setContent {
            ParlanceTheme {
                PlanFinderContent(
                    onBack = {},
                    viewModel = viewModel,
                    onLaunchCalendarIntent = { intent ->
                        if (throwNoCalendarApp) throw ActivityNotFoundException("no calendar")
                        launchedIntent = intent
                    },
                    initialText = initialText,
                    onAddReminder = { title, startMillis ->
                        reminderTitle = title
                        reminderStartMillis = startMillis
                        true
                    },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun runFindHighlightPickersCalendarAndReminderFlow() {
        show()

        composeRule.onNodeWithTag(PlanFinderTags.MESSAGE_INPUT).performScrollTo()
            .performTextInput("Want to grab coffee Friday at 7pm?")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(PlanFinderTags.HIGHLIGHT_PREVIEW).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(PlanFinderTags.mentionCard(0)).performScrollTo().assertIsDisplayed()

        // Open and confirm Material 3 date picker dialog
        composeRule.onNodeWithTag(PlanFinderTags.DATE_PICKER_BUTTON).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PlanFinderTags.DATE_PICKER_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(PlanFinderTags.DATE_PICKER_CONFIRM).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PlanFinderTags.DATE_PICKER_DIALOG).assertDoesNotExist()

        // Open and confirm Material 3 start time picker dialog
        composeRule.onNodeWithTag(PlanFinderTags.START_TIME_BUTTON).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PlanFinderTags.TIME_PICKER_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(PlanFinderTags.TIME_PICKER_CONFIRM).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PlanFinderTags.TIME_PICKER_DIALOG).assertDoesNotExist()

        composeRule.onNodeWithTag(PlanFinderTags.TITLE_INPUT).performScrollTo()
            .performTextReplacement("Evening Coffee (TEST DATA)")
        composeRule.onNodeWithTag(PlanFinderTags.PLACE_INPUT).performScrollTo()
            .performTextInput("Harbor Cafe")

        // Remind me too callback
        composeRule.onNodeWithTag(PlanFinderTags.REMIND_ME_TOO).performScrollTo().performClick()
        composeRule.waitForIdle()
        val expectedStartMillis = (viewModel.resolution as DraftResolution.Valid).event.start.toInstant().toEpochMilli()
        assertEquals("Evening Coffee (TEST DATA)", reminderTitle)
        assertEquals(expectedStartMillis, reminderStartMillis)

        // Add to calendar intent
        composeRule.onNodeWithTag(PlanFinderTags.ADD_TO_CALENDAR).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertNotNull(launchedIntent)
        assertEquals(Intent.ACTION_INSERT, launchedIntent!!.action)
        assertEquals("Evening Coffee (TEST DATA)", launchedIntent!!.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals("Harbor Cafe", launchedIntent!!.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenFindEditPickersAndAddToCalendar() = runFindHighlightPickersCalendarAndReminderFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysFindEditPickersAndAddToCalendar() = runFindHighlightPickersCalendarAndReminderFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenFindEditPickersAndAddToCalendar() = runFindHighlightPickersCalendarAndReminderFlow()

    @Test
    @Config(qualifiers = INNER)
    fun ambiguousDateChoicePastWarningAndNoCalendarMessageWork() {
        throwNoCalendarApp = true
        show()

        composeRule.onNodeWithTag(PlanFinderTags.MESSAGE_INPUT).performScrollTo()
            .performTextInput("Dinner on 3/4 at 7pm?")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(PlanFinderTags.AMBIGUOUS_BOX).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(PlanFinderTags.dateChoiceChip(1)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("2027-04-03", viewModel.draft.dateText)

        // Picking a past date/time shows past warning
        composeRule.runOnIdle {
            viewModel.onDatePicked(LocalDate.of(2026, 12, 23))
            viewModel.onStartTimePicked(LocalTime.of(9, 0))
            viewModel.onEndTimePicked(LocalTime.of(10, 0))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PlanFinderTags.PAST_WARNING).performScrollTo().assertIsDisplayed()

        // Trying Add to calendar when no calendar app exists shows plain message
        composeRule.onNodeWithTag(PlanFinderTags.ADD_TO_CALENDAR).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(PlanFinderTags.NOTICE).performScrollTo()
            .assertTextContains("No calendar app", substring = true)
    }

    @Test
    @Config(qualifiers = COVER)
    fun initialTextPopulatesOnceAndUnfoldingKeepsEditsWithoutReapplyingAfterClear() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show(initialText = "Walk tomorrow at 6pm (TEST DATA)")

        assertEquals("Walk tomorrow at 6pm (TEST DATA)", viewModel.messageText)
        composeRule.onNodeWithTag(PlanFinderTags.PLACE_INPUT).performScrollTo()
            .performTextInput("Bayfront Park")
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        assertEquals("Walk tomorrow at 6pm (TEST DATA)", viewModel.messageText)
        assertEquals("Bayfront Park", viewModel.draft.place)
        composeRule.onNodeWithTag(PlanFinderTags.PLACE_INPUT)
            .performScrollTo()
            .assertTextContains("Bayfront Park", substring = true)

        // Clear drops everything and unfolding again does NOT re-populate initialText
        composeRule.onNodeWithTag(PlanFinderTags.CLEAR_BUTTON).performScrollTo().performClick()
        composeRule.waitForIdle()
        RuntimeEnvironment.setQualifiers(COVER)
        composeRule.waitForIdle()
        assertEquals("", viewModel.messageText)
    }

    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private companion object {
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
    }
}
