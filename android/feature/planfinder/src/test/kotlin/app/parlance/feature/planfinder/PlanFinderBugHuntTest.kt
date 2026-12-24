package app.parlance.feature.planfinder

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.feature.planfinder.di.PlanFinderClock
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. Covers reminder failure resilience, updated privacy copy, and scrollable date picker across Fold8 sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PlanFinderBugHuntTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fixedClock = object : PlanFinderClock {
        override fun now(): ZonedDateTime =
            ZonedDateTime.of(2026, 12, 24, 10, 0, 0, 0, ZoneId.of("America/Chicago"))
    }

    @Test @Config(qualifiers = "w475dp-h751dp") fun reminderFailureAndPickerCover() = exercise()
    @Test @Config(qualifiers = "w751dp-h475dp") fun reminderFailureAndPickerSideways() = exercise()
    @Test @Config(qualifiers = "w739dp-h979dp") fun reminderFailureAndPickerInner() = exercise()

    private fun exercise() {
        val vm = PlanFinderViewModel(fixedClock)
        var calls = 0
        compose.setContent {
            ParlanceTheme {
                PlanFinderContent(
                    onBack = {},
                    viewModel = vm,
                    onLaunchCalendarIntent = {},
                    initialText = "TEST DATA Coffee tomorrow at 7pm",
                    onAddReminder = { _, _ ->
                        calls++
                        if (calls == 1) throw IllegalStateException("TEST DATA keystore locked")
                        throw UnsatisfiedLinkError("TEST DATA sqlcipher unavailable")
                    },
                )
            }
        }
        compose.waitForIdle()

        // Privacy note accurately reflects Remind me too instead of claiming nothing is saved.
        compose.onNodeWithTag(PlanFinderTags.PRIVACY_NOTE).performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Remind me too", substring = true)

        // Date picker opens and confirms cleanly on cover, sideways cover, and inner screens.
        compose.onNodeWithTag(PlanFinderTags.DATE_PICKER_BUTTON).performScrollTo().performClick()
        compose.onNodeWithTag(PlanFinderTags.DATE_PICKER_DIALOG).assertIsDisplayed()
        compose.onNodeWithTag(PlanFinderTags.DATE_PICKER_CONFIRM).performClick()

        // Both Exception and LinkageError from onAddReminder show REMINDER_FAILED instead of crashing.
        compose.onNodeWithTag(PlanFinderTags.REMIND_ME_TOO).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(PlanFinderNotice.REMINDER_FAILED, vm.notice)

        vm.dismissNotice()
        compose.onNodeWithTag(PlanFinderTags.REMIND_ME_TOO).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(PlanFinderNotice.REMINDER_FAILED, vm.notice)
        assertEquals(2, calls)
    }
}
