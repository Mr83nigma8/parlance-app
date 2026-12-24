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
 * (Robolectric). TEST DATA throughout.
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

    @Before
    fun setUp() {
        viewModel = PlanFinderViewModel(clock)
        launchedIntent = null
        throwNoCalendarApp = false
    }

    private fun show() {
        composeRule.setContent {
            ParlanceTheme {
                PlanFinderContent(
                    onBack = {},
                    viewModel = viewModel,
                    onLaunchCalendarIntent = { intent ->
                        if (throwNoCalendarApp) throw ActivityNotFoundException("no calendar")
                        launchedIntent = intent
                    },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun runFindHighlightEditAndCalendarIntentFlow() {
        show()

        composeRule.onNodeWithTag(PlanFinderTags.MESSAGE_INPUT).performScrollTo()
            .performTextInput("Want to grab coffee Friday at 7pm?")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(PlanFinderTags.HIGHLIGHT_PREVIEW).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(PlanFinderTags.mentionCard(0)).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag(PlanFinderTags.TITLE_INPUT).performScrollTo()
            .performTextReplacement("Evening Coffee (TEST DATA)")
        composeRule.onNodeWithTag(PlanFinderTags.PLACE_INPUT).performScrollTo()
            .performTextInput("Harbor Cafe")
        composeRule.onNodeWithTag(PlanFinderTags.ADD_TO_CALENDAR).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertNotNull(launchedIntent)
        assertEquals(Intent.ACTION_INSERT, launchedIntent!!.action)
        assertEquals("Evening Coffee (TEST DATA)", launchedIntent!!.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals("Harbor Cafe", launchedIntent!!.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenFindEditAndAddToCalendar() = runFindHighlightEditAndCalendarIntentFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysFindEditAndAddToCalendar() = runFindHighlightEditAndCalendarIntentFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenFindEditAndAddToCalendar() = runFindHighlightEditAndCalendarIntentFlow()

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

        // Setting a past date/time shows past warning
        composeRule.onNodeWithTag(PlanFinderTags.DATE_INPUT).performScrollTo().performTextReplacement("2026-12-23")
        composeRule.onNodeWithTag(PlanFinderTags.START_INPUT).performScrollTo().performTextReplacement("09:00")
        composeRule.onNodeWithTag(PlanFinderTags.END_INPUT).performScrollTo().performTextReplacement("10:00")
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
    fun unfoldingKeepsPastedMessageAndEditedPlace() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()

        composeRule.onNodeWithTag(PlanFinderTags.MESSAGE_INPUT).performScrollTo()
            .performTextInput("Walk tomorrow at 6pm (TEST DATA)")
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
