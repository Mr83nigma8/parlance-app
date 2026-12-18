package app.parlance.feature.keyboard

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The phone's keyboards and the owner's main keyboard. Android's keyboard list is Robolectric's
 * stand-in (ShadowInputMethodManager), filled with made-up keyboards.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class KeyboardSetupTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    // Made-up entries in Android's keyboard list, built with InputMethodInfo's constructor for tests.
    private val parlance = keyboard(context.packageName, ParlanceKeyboardService::class.java.name, "Parlance Keyboard")
    private val samsung = keyboard("com.example.samsung", "com.example.samsung.KeyboardService", "Samsung Keyboard")
    private val gboard = keyboard("com.example.gboard", "com.example.gboard.KeyboardService", "Gboard")

    private fun keyboard(packageName: String, className: String, label: String) =
        InputMethodInfo(packageName, className, label, null)

    private fun turnOn(vararg keyboards: InputMethodInfo) {
        shadowOf(context.getSystemService(InputMethodManager::class.java)).setEnabledInputMethodInfoList(keyboards.toList())
    }

    @Test
    fun parlanceKeyboardIsOnOnlyWhenTurnedOnInThePhonesList() {
        val setup = AndroidKeyboardSetup(context)
        turnOn(samsung)
        assertFalse(setup.isParlanceKeyboardOn())

        turnOn(samsung, parlance)
        assertTrue(setup.isParlanceKeyboardOn())
    }

    @Test
    fun theChoicesAreTheOtherTurnedOnKeyboardsByName() {
        turnOn(samsung, parlance, gboard)

        assertEquals(
            listOf(KeyboardChoice(samsung.id, "Samsung Keyboard"), KeyboardChoice(gboard.id, "Gboard")),
            AndroidKeyboardSetup(context).switchBackChoices(),
        )
    }

    @Test
    fun theMainKeyboardIsRememberedAcrossRestarts() {
        turnOn(samsung, parlance, gboard)
        AndroidKeyboardSetup(context).chooseMainKeyboard(gboard.id)

        val afterRestart = AndroidKeyboardSetup(context)

        assertEquals(gboard.id, afterRestart.mainKeyboardId())
        assertEquals(gboard.id, afterRestart.usableMainKeyboardId())
        assertEquals(KeyboardReadiness.READY, afterRestart.readiness())
    }

    @Test
    fun onlyTheMainKeyboardsIdIsStored() {
        turnOn(samsung, parlance)
        AndroidKeyboardSetup(context).chooseMainKeyboard(samsung.id)

        val stored = context.getSharedPreferences("parlance-keyboard", Context.MODE_PRIVATE).all

        assertEquals(mapOf("main_keyboard_id" to samsung.id), stored)
    }

    @Test
    fun aMainKeyboardThatWasTurnedOffIsNotUsed() {
        turnOn(samsung, parlance, gboard)
        val setup = AndroidKeyboardSetup(context)
        setup.chooseMainKeyboard(gboard.id)

        turnOn(samsung, parlance)

        assertEquals(gboard.id, setup.mainKeyboardId())
        assertNull(setup.usableMainKeyboardId())
        assertEquals(KeyboardReadiness.NO_MAIN_KEYBOARD, setup.readiness())
    }

    @Test
    fun readinessSaysWhatsMissing() {
        val setup = FakeKeyboardSetup(parlanceOn = false)
        assertEquals(KeyboardReadiness.TURNED_OFF, setup.readiness())

        setup.parlanceOn = true
        setup.main = null
        assertEquals(KeyboardReadiness.NO_MAIN_KEYBOARD, setup.readiness())

        setup.chooseMainKeyboard(TEST_MAIN_KEYBOARD)
        assertEquals(KeyboardReadiness.READY, setup.readiness())
    }

    @Test
    fun voiceOnlyInputAndParlanceItselfAreNotOffered() {
        val enabled = listOf(
            EnabledKeyboard("a/.Keyboard", "A Keyboard", "a", listOf("keyboard")),
            EnabledKeyboard("v/.Voice", "Voice typing", "v", listOf("voice")),
            EnabledKeyboard("m/.Mixed", "Mixed", "m", listOf("voice", "keyboard")),
            EnabledKeyboard("n/.NoSubtypes", "No subtypes", "n", emptyList()),
            EnabledKeyboard("me/.Parlance", "Parlance Keyboard", "me", listOf("keyboard")),
        )

        assertEquals(
            listOf("A Keyboard", "Mixed", "No subtypes"),
            keyboardChoices(enabled, ownPackage = "me").map { it.label },
        )
    }

    @Test
    fun openKeyboardListOpensThePhonesKeyboardSettings() {
        assertTrue(openKeyboardList(context))

        val started = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity
        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, started.action)
    }
}
