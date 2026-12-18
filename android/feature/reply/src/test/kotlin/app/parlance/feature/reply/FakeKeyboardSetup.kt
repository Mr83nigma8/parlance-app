package app.parlance.feature.reply

import app.parlance.feature.keyboard.KeyboardChoice
import app.parlance.feature.keyboard.KeyboardSetup

/** TEST ONLY: the ID of a made-up main keyboard. */
const val TEST_MAIN_KEYBOARD = "com.example.keyboard/.TestKeyboardService"

/**
 * TEST FAKE: the phone's keyboards, kept in memory instead of asking Android. By default Parlance
 * Keyboard is on and a main keyboard is chosen.
 */
class FakeKeyboardSetup(
    var parlanceOn: Boolean = true,
    var main: String? = TEST_MAIN_KEYBOARD,
) : KeyboardSetup {
    override fun isParlanceKeyboardOn(): Boolean = parlanceOn

    override fun switchBackChoices(): List<KeyboardChoice> = listOf(KeyboardChoice(TEST_MAIN_KEYBOARD, "Test Keyboard"))

    override fun mainKeyboardId(): String? = main

    override fun chooseMainKeyboard(id: String) {
        main = id
    }
}
