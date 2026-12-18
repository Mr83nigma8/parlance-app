package app.parlance.feature.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import java.lang.reflect.Proxy

/** TEST ONLY: the ID of a made-up main keyboard. */
const val TEST_MAIN_KEYBOARD = "com.example.keyboard/.TestKeyboardService"

/** TEST ONLY: what a chat app's message box tells keyboards about itself. */
fun messageBox(): EditorInfo = EditorInfo().apply {
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE or
        InputType.TYPE_TEXT_FLAG_MULTI_LINE
    hintText = "Message"
}

/** TEST ONLY: what a password box tells keyboards about itself. */
fun passwordBox(): EditorInfo = EditorInfo().apply {
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    hintText = "Password"
}

/**
 * TEST FAKE: stands in for a chat app's message box. It records what commitText puts in, and fails
 * the test if Parlance Keyboard calls anything else on the box, such as reading the text already
 * there. [takesText] false plays an app that refuses the text.
 */
class FakeInputConnection(var takesText: Boolean = true) : InputConnection by onlyCommitTextAllowed() {
    val committed = mutableListOf<String>()

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        committed += text.toString()
        return takesText
    }
}

private fun onlyCommitTextAllowed(): InputConnection = Proxy.newProxyInstance(
    InputConnection::class.java.classLoader,
    arrayOf(InputConnection::class.java),
) { _, method, _ ->
    throw AssertionError("Parlance Keyboard called ${method.name} on the box; only commitText is allowed")
} as InputConnection

/** TEST FAKE: the box the keyboard is open over, set by the test instead of by Android. */
class FakeInputTarget(
    var info: EditorInfo? = messageBox(),
    var box: FakeInputConnection? = FakeInputConnection(),
) : InputTarget {
    override fun editorInfo(): EditorInfo? = info

    override fun connection(): InputConnection? = box
}

/**
 * TEST FAKE: records the keyboard's switch calls, named after Android's, instead of switching
 * keyboards. The test decides what Android answers and whether Parlance Keyboard is still showing.
 */
class FakeSwitcher(
    var mainKeyboard: String? = TEST_MAIN_KEYBOARD,
    var switchAccepted: Boolean = true,
    var previousAccepted: Boolean = true,
    var stillShowing: Boolean = false,
) : KeyboardSwitcher {
    val calls = mutableListOf<String>()

    override fun mainKeyboardId(): String? = mainKeyboard

    override fun switchTo(id: String): Boolean {
        calls += "switchInputMethod($id)"
        return switchAccepted
    }

    override fun switchToPrevious(): Boolean {
        calls += "switchToPreviousInputMethod"
        return previousAccepted
    }

    override fun showKeyboardList() {
        calls += "showInputMethodPicker"
    }

    override fun isStillShowing(): Boolean = stillShowing
}

/** TEST FAKE: a clock the test moves by hand, in place of the main thread's timer. */
class FakeScheduler : Scheduler {
    private class Task(val dueAt: Long, val action: () -> Unit)

    private val tasks = mutableListOf<Task>()
    private var now = 0L

    val pendingCount: Int get() = tasks.size

    override fun schedule(delayMillis: Long, action: () -> Unit): () -> Unit {
        val task = Task(now + delayMillis, action)
        tasks += task
        return { tasks.remove(task) }
    }

    /** Moves the clock forward, running whatever comes due. */
    fun advanceBy(millis: Long) {
        now += millis
        val due = tasks.filter { it.dueAt <= now }
        tasks.removeAll(due)
        due.forEach { it.action() }
    }
}

/** TEST FAKE: the phone's keyboards and the main keyboard, kept in memory instead of asking Android. */
class FakeKeyboardSetup(
    var parlanceOn: Boolean = true,
    var choices: List<KeyboardChoice> = listOf(KeyboardChoice(TEST_MAIN_KEYBOARD, "Test Keyboard")),
    var main: String? = TEST_MAIN_KEYBOARD,
) : KeyboardSetup {
    override fun isParlanceKeyboardOn(): Boolean = parlanceOn

    override fun switchBackChoices(): List<KeyboardChoice> = choices

    override fun mainKeyboardId(): String? = main

    override fun chooseMainKeyboard(id: String) {
        main = id
    }
}
