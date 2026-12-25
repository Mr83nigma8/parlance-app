package app.parlance

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import app.parlance.lock.LockModule
import app.parlance.lock.PhoneLock
import app.parlance.lock.PhoneUnlock
import app.parlance.lock.UNLOCK_TAG
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSystemClock

/** TEST FAKE: Android's fingerprint sheet. The test decides when it says yes. */
@Implements(LockModule::class, isInAndroidSdk = false)
class FakePhoneUnlockModule {
    @Implementation
    fun providePhoneUnlock(): PhoneUnlock = PhoneUnlock { _: Activity, onUnlocked -> asked += onUnlocked }

    companion object {
        val asked = mutableListOf<() -> Unit>()
    }
}

/** The optional lock, around the real app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], shadows = [FakePhoneUnlockModule::class], instrumentedPackages = ["app.parlance.lock"])
class AppLockTest {
    @get:Rule val ui = createEmptyComposeRule()

    private val app: Application = RuntimeEnvironment.getApplication()
    private val asked get() = FakePhoneUnlockModule.asked

    private fun screenLock(set: Boolean) = shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(set)

    @Before
    fun aPhoneWithAScreenLock() {
        asked.clear()
        screenLock(true)
    }

    @After
    fun offAgain() = PhoneLock(app).setOn(false)

    private fun home() = ui.onNodeWithText("Get reply ideas")

    @Test
    fun offParlanceOpensWithoutAsking() {
        ActivityScenario.launch(MainActivity::class.java).use {
            home().assertExists()
            assertEquals(0, asked.size)
        }
    }

    @Test
    fun onItAsksAtTheStartAndAgainOnlyAfterAWhileAway() {
        PhoneLock(app).setOn(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ui.onNodeWithText("Parlance is locked").assertIsDisplayed()
            home().assertDoesNotExist()
            assertEquals("It asks by itself", 1, asked.size)
            // He closed Android's sheet, then changed his mind.
            ui.onNodeWithTag(UNLOCK_TAG).performClick()
            assertEquals(2, asked.size)

            ui.runOnIdle { asked.last()() }
            home().assertExists()

            // Off to a chat with a copied reply, and back.
            scenario.moveToState(Lifecycle.State.CREATED)
            ShadowSystemClock.advanceBy(Duration.ofMinutes(4))
            scenario.moveToState(Lifecycle.State.RESUMED)
            home().assertExists()

            scenario.moveToState(Lifecycle.State.CREATED)
            ShadowSystemClock.advanceBy(Duration.ofMinutes(6))
            scenario.moveToState(Lifecycle.State.RESUMED)
            home().assertDoesNotExist()
            assertEquals(3, asked.size)
        }
    }

    @Test
    fun withoutAScreenLockOnThePhoneItCantLockHimOut() {
        PhoneLock(app).setOn(true)
        screenLock(false)
        ActivityScenario.launch(MainActivity::class.java).use { home().assertExists() }
    }
}
