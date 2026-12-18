package app.parlance.feature.keyboard

/**
 * What Parlance Keyboard asks Android when it hands the phone back. [ParlanceKeyboardService]
 * implements it with Android's calls; tests use a labeled fake.
 */
interface KeyboardSwitcher {
    /** The main keyboard the owner chose in Settings, if it's still turned on; otherwise null. */
    fun mainKeyboardId(): String?

    /** Asks Android to switch to the keyboard [id] (`switchInputMethod`). False if Android refused. */
    fun switchTo(id: String): Boolean

    /** Asks Android for the keyboard used before this one (`switchToPreviousInputMethod`). False if it can't. */
    fun switchToPrevious(): Boolean

    /** Shows Android's keyboard list, so the owner can pick a keyboard (`showInputMethodPicker`). */
    fun showKeyboardList()

    /** True while Parlance Keyboard is still on screen, which means no switch has happened. */
    fun isStillShowing(): Boolean
}

/** Runs code later on the keyboard's thread: the main thread on the phone, a hand-moved clock in tests. */
fun interface Scheduler {
    /** Runs [action] after [delayMillis]. The function it returns cancels the action. */
    fun schedule(delayMillis: Long, action: () -> Unit): () -> Unit
}

/** The way back to the owner's keyboard that Parlance Keyboard took. */
enum class ReturnStep {
    /** The main keyboard chosen in Settings. */
    MAIN_KEYBOARD,

    /** The keyboard used before Parlance Keyboard. */
    PREVIOUS_KEYBOARD,

    /** Android's keyboard list, for the owner to pick from. */
    KEYBOARD_LIST,
}

/**
 * Hands the phone back to the owner's keyboard after Parlance Keyboard inserts a reply, or when the
 * owner taps Back to my keyboard (issue #27). The prototype used only the previous keyboard, which
 * on the owner's Galaxy Z Fold8 worked only some of the time, so there are three steps:
 *
 * 1. The main keyboard the owner chose in Settings, with `switchInputMethod(id)`.
 * 2. The previous keyboard, with `switchToPreviousInputMethod()`, when no main keyboard is chosen,
 *    it's no longer turned on, Android refuses, or Parlance Keyboard is still on screen
 *    [checkDelayMillis] later.
 * 3. Android's keyboard list, when that fails too, so the owner is never stuck.
 *
 * Android doesn't say whether a switch worked. When it works, Android closes Parlance Keyboard
 * and the service calls [cancel]; if the keyboard is still showing after [checkDelayMillis], the
 * next step runs.
 */
class KeyboardReturn(
    private val switcher: KeyboardSwitcher,
    private val scheduler: Scheduler,
    private val checkDelayMillis: Long = CHECK_DELAY_MILLIS,
) {
    private var cancelCheck: (() -> Unit)? = null

    /** Starts the way back and returns the first step taken. */
    fun start(): ReturnStep {
        cancel()
        val main = switcher.mainKeyboardId()
        if (main != null && switcher.switchTo(main)) {
            checkLater(::tryPreviousKeyboard)
            return ReturnStep.MAIN_KEYBOARD
        }
        return tryPreviousKeyboard()
    }

    /** Stops a pending check, for example because Android closed Parlance Keyboard. */
    fun cancel() {
        cancelCheck?.invoke()
        cancelCheck = null
    }

    private fun tryPreviousKeyboard(): ReturnStep {
        if (switcher.switchToPrevious()) {
            checkLater(::showKeyboardList)
            return ReturnStep.PREVIOUS_KEYBOARD
        }
        return showKeyboardList()
    }

    private fun showKeyboardList(): ReturnStep {
        switcher.showKeyboardList()
        return ReturnStep.KEYBOARD_LIST
    }

    private fun checkLater(nextStep: () -> ReturnStep) {
        cancelCheck = scheduler.schedule(checkDelayMillis) {
            cancelCheck = null
            if (switcher.isStillShowing()) nextStep()
        }
    }

    companion object {
        /** A switch that works closes Parlance Keyboard within a few hundred milliseconds. */
        const val CHECK_DELAY_MILLIS: Long = 1_000L
    }
}
