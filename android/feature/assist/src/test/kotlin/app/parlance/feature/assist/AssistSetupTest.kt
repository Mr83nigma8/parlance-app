package app.parlance.feature.assist

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/** What Settings reads about screen reading and the bubble, on Android 17 with Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AssistSetupTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val setup = AndroidAssistSetup(app)

    @After
    fun allowNothing() {
        ShadowSettings.setCanDrawOverlays(false)
    }

    @Test
    fun screenReadingIsOffUntilTheOwnerTurnsItOn() {
        assertFalse(setup.isScreenReadingOn())
    }

    /** Right after an update Android is still starting it, and the home screen said the bubble was off (2026-12-28). */
    @Test
    fun screenReadingCountsAsOnAsSoonAsHeTurnedItOn() {
        val other = "com.example.reader/com.example.reader.ReaderService"
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, other)
        assertFalse(setup.isScreenReadingOn())

        val own = "${app.packageName}/app.parlance.feature.assist.AssistAccessibilityService"
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "$other:$own")
        assertTrue(setup.isScreenReadingOn())
    }

    @Test
    fun onlyParlancesOwnServiceCountsAsScreenReading() {
        val parlance = "app.parlance.debug/app.parlance.feature.assist.AssistAccessibilityService"

        assertTrue(isOwnService(parlance, "app.parlance.debug"))
        assertFalse(isOwnService(parlance, "app.parlance"))
        assertFalse(isOwnService("com.example.reader/.ReaderService", "app.parlance.debug"))
        assertFalse(isOwnService(null, "app.parlance.debug"))
    }

    @Test
    fun appearOnTopFollowsAndroid() {
        assertFalse(setup.canAppearOnTop())
        ShadowSettings.setCanDrawOverlays(true)
        assertTrue(setup.canAppearOnTop())
        assertTrue(Settings.canDrawOverlays(app))
    }

    @Test
    fun theBubbleIsOnUntilTurnedOffAndOnlyThatChoiceIsStored() {
        assertTrue(setup.isBubbleOn())

        setup.setBubbleOn(false)
        assertFalse(setup.isBubbleOn())
        assertFalse(setup.isBubbleShowing())
        val stored = app.getSharedPreferences("assist_bubble", Context.MODE_PRIVATE).all
        assertEquals(mapOf("hidden" to true), stored)

        // Without "Appear on top" the bubble can't show, but the choice is kept for when it's allowed.
        setup.setBubbleOn(true)
        assertTrue(setup.isBubbleOn())
        assertFalse(setup.isBubbleShowing())
        setup.showBubbleIfWanted()
        assertFalse(setup.isBubbleShowing())
    }

    @Test
    fun theBubbleTakesPicturesUntilHeWantsOnlyTheWords() {
        assertTrue(setup.takesPictures())

        setup.setTakesPictures(false)

        assertFalse(setup.takesPictures())
        assertEquals(mapOf("words_only" to true), app.getSharedPreferences("assist_bubble", Context.MODE_PRIVATE).all)
        assertFalse("Without screen reading there's nothing to take them with", BubblePictures.canTake(app))
    }

    @Test
    fun hePicturesAreCheckedUntilHeSaysOtherwise() {
        assertFalse(setup.goesStraightToIdeas())
        setup.setGoesStraightToIdeas(true)
        assertTrue(setup.goesStraightToIdeas())
    }

    @Test
    fun theSettingsButtonsOpenThePhonesScreens() {
        assertTrue(openScreenReadingSettings(app))
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(app).nextStartedActivity.action)

        assertTrue(openAppearOnTopSettings(app))
        val overlay = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, overlay.action)
        assertEquals("package:${app.packageName}", overlay.dataString)

        assertTrue(openAppInfo(app))
        val info = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, info.action)
        assertEquals("package:${app.packageName}", info.dataString)
    }
}
