package app.parlance.feature.dashboard

import android.Manifest
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.designsystem.theme.ParlanceTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The dashboard at the Galaxy Z Fold8's sizes, on Android 17 with Robolectric. TEST DATA throughout. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DashboardScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var world: DashboardTestWorld
    private lateinit var model: DashboardViewModel

    @Before
    fun setUp() {
        world = DashboardTestWorld()
    }

    @After
    fun tearDown() = world.close()

    private fun show() {
        model = DashboardViewModel(world.center)
        composeRule.setContent { ParlanceTheme { DashboardContent(onBack = {}, viewModel = model) } }
        settle("the dashboard") { model.loaded }
    }

    private fun settle(what: String, condition: () -> Boolean) {
        waitUntil(what, condition)
        composeRule.waitForIdle()
    }

    private fun tag(tag: String) = composeRule.onNodeWithTag(tag)

    private fun checkEverything() {
        val cleo = world.person("Cleo Marrowick", birthday = "January 2").value
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-24T09:00", cleo))) }
        show()

        // Home
        tag(DashboardTags.TURN_ON).performScrollTo().assertIsDisplayed()
        tag(DashboardTags.upcoming(NoticeKeys.birthday(cleo))).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Cleo Marrowick's birthday").assertExists()
        tag(DashboardTags.reminder("a")).performScrollTo().assertIsDisplayed()
        tag(DashboardTags.person(cleo)).performScrollTo().assertIsDisplayed()
        tag(DashboardTags.snooze("a")).performScrollTo().performClick()
        tag(DashboardTags.snoozeFor(SnoozeStep.WEEK)).performClick()
        settle("snoozed") { model.lists.reminders.single().status == ReminderStatus.SNOOZED }

        // Writing a reminder, with both pickers
        tag(DashboardTags.addFor(cleo)).performScrollTo().performClick()
        tag(DashboardTags.SAVE).performScrollTo().assertIsNotEnabled()
        tag(DashboardTags.TEXT).performScrollTo().performTextInput("Ask about the ferry")
        tag(DashboardTags.choosePerson(cleo)).performScrollTo().assertIsSelected()
        for (picker in listOf(DashboardTags.DATE, DashboardTags.TIME)) {
            tag(picker).performScrollTo().performClick()
            tag(DashboardTags.PICKER_OK).assertIsDisplayed().performClick()
            tag(DashboardTags.PICKER_OK).assertDoesNotExist()
        }
        tag(DashboardTags.SAVE).performScrollTo().assertIsEnabled().performClick()
        settle("saved") { model.page == DashboardPage.HOME }
        val written = world.store.state!!.reminders.last()
        assertEquals("Ask about the ferry", written.text)
        assertEquals("the pickers keep what was there", "2026-12-24T10:00", written.at)

        // Settings
        tag(DashboardTags.SETTINGS).performClick()
        tag(DashboardTags.QUIET_START).performScrollTo().assertIsDisplayed()
        tag(DashboardTags.limit(5)).performScrollTo().assertIsSelected()
        tag(DashboardTags.holiday("NEW_YEARS_EVE")).performScrollTo().assertIsOff().performClick()
        settle("the holiday") { world.store.state!!.holidays.isNotEmpty() && model.state!!.holidays.isNotEmpty() }
        tag(DashboardTags.holiday("NEW_YEARS_EVE")).assertIsOn()
        tag(DashboardTags.BACK).performClick()
        tag(DashboardTags.ADD).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreen() = checkEverything()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverScreenSideways() = checkEverything()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreen() = checkEverything()

    @Test
    @Config(qualifiers = COVER)
    fun anEmptyDashboardSaysWhatToAddAndWhere() {
        show()
        composeRule.onNodeWithText("on someone's page in People", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("No reminders yet", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Nobody yet", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldingKeepsAHalfWrittenReminderAndSavedStateNeverHoldsIt() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        world.person("Cleo Marrowick")
        show()
        tag(DashboardTags.ADD).performScrollTo().performClick()
        tag(DashboardTags.TEXT).performTextInput("Ask about the ferry")
        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()
        tag(DashboardTags.TEXT).performScrollTo().assertTextContains("Ask about the ferry")
        RuntimeEnvironment.setQualifiers(COVER)
        composeRule.waitForIdle()
        tag(DashboardTags.TEXT).performScrollTo().assertTextContains("Ask about the ferry")

        val saved = Bundle()
        composeRule.runOnIdle { InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved) }
        assertFalse("there's saved state to search", saved.isEmpty)
        val parcel = Parcel.obtain()
        parcel.writeBundle(saved)
        val written = parcel.marshall()
        parcel.recycle()
        for (text in listOf("ferry", "Marrowick")) {
            assertFalse(text, written.containsSequence(text.toByteArray(Charsets.UTF_16LE)) || written.containsSequence(text.toByteArray()))
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun androidAsksForPermissionOnlyWhenNotificationsAreTurnedOn() {
        world.notifier.blocked = true
        show()
        assertNull(shadowOf(composeRule.activity).lastRequestedPermission)
        tag(DashboardTags.TURN_ON).performScrollTo().performClick()
        composeRule.waitForIdle()
        val asked = shadowOf(composeRule.activity).lastRequestedPermission.requestedPermissions.toList()
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked)
        assertFalse(world.store.state!!.notificationsOn)

        composeRule.runOnIdle { model.onPermissionDenied() }
        tag(DashboardTags.OPEN_ANDROID_SETTINGS).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun deletingAsksFirst() {
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-24T09:00"))) }
        show()
        tag(DashboardTags.delete("a")).performScrollTo().performClick()
        assertTrue(world.store.state!!.reminders.isNotEmpty())
        tag(DashboardTags.DELETE_CONFIRM).performClick()
        settle("deleted") { model.lists.reminders.isEmpty() }
        tag(DashboardTags.reminder("a")).assertDoesNotExist()
    }

    /** MainActivity's manifest entry handles these changes itself, so the test's activity must too. */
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
