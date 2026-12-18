package app.parlance.feature.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Each step of the way back to the owner's keyboard (issue #27), with the switch calls faked
 * (FakeSwitcher) and the clock moved by hand (FakeScheduler).
 */
class KeyboardReturnTest {

    private val switcher = FakeSwitcher()
    private val scheduler = FakeScheduler()
    private val keyboardReturn = KeyboardReturn(switcher, scheduler)

    private val main = "switchInputMethod($TEST_MAIN_KEYBOARD)"
    private val previous = "switchToPreviousInputMethod"
    private val list = "showInputMethodPicker"

    @Test
    fun theChosenMainKeyboardComesBackFirst() {
        assertEquals(ReturnStep.MAIN_KEYBOARD, keyboardReturn.start())

        // Android switched: Parlance Keyboard is no longer showing when the check runs.
        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS)

        assertEquals(listOf(main), switcher.calls)
    }

    @Test
    fun withoutAMainKeyboardThePreviousKeyboardComesBack() {
        switcher.mainKeyboard = null

        assertEquals(ReturnStep.PREVIOUS_KEYBOARD, keyboardReturn.start())
        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS)

        assertEquals(listOf(previous), switcher.calls)
    }

    @Test
    fun ifAndroidRefusesTheMainKeyboardThePreviousOneComesBack() {
        switcher.switchAccepted = false

        assertEquals(ReturnStep.PREVIOUS_KEYBOARD, keyboardReturn.start())

        assertEquals(listOf(main, previous), switcher.calls)
    }

    @Test
    fun ifTheSwitchToTheMainKeyboardDoesNothingThePreviousOneIsTriedAfterTheCheck() {
        switcher.stillShowing = true

        keyboardReturn.start()
        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS - 1)
        assertEquals(listOf(main), switcher.calls)

        scheduler.advanceBy(1)
        assertEquals(listOf(main, previous), switcher.calls)
    }

    @Test
    fun ifNothingWorksTheKeyboardListAppears() {
        switcher.stillShowing = true

        keyboardReturn.start()
        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS)
        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS)

        assertEquals(listOf(main, previous, list), switcher.calls)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun ifThereIsNoPreviousKeyboardTheListAppearsStraightAway() {
        switcher.mainKeyboard = null
        switcher.previousAccepted = false

        assertEquals(ReturnStep.KEYBOARD_LIST, keyboardReturn.start())

        assertEquals(listOf(previous, list), switcher.calls)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun whenAndroidClosesTheKeyboardThePendingCheckIsDropped() {
        switcher.stillShowing = true
        keyboardReturn.start()

        keyboardReturn.cancel()
        scheduler.advanceBy(10 * KeyboardReturn.CHECK_DELAY_MILLIS)

        assertEquals(listOf(main), switcher.calls)
    }

    @Test
    fun startingAgainReplacesTheEarlierCheck() {
        switcher.stillShowing = true
        keyboardReturn.start()
        keyboardReturn.start()

        assertEquals(1, scheduler.pendingCount)
        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS)

        assertEquals(listOf(main, main, previous), switcher.calls)
    }
}
