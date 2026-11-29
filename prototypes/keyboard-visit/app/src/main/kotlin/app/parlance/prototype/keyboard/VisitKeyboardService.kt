package app.parlance.prototype.keyboard

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView

/**
 * Prototype of X Keyboard's "visit mode": the user switches to this keyboard,
 * taps a sample reply, the text is inserted, and the phone goes straight back
 * to their usual keyboard. Nothing typed is logged or stored, and the app has
 * no network permission.
 */
class VisitKeyboardService : InputMethodService() {

    private var status: TextView? = null
    private var suggestionButtons: List<Button> = emptyList()

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_panel, null)
        status = view.findViewById(R.id.status)
        suggestionButtons = listOf(R.id.suggestion_1, R.id.suggestion_2, R.id.suggestion_3)
            .map { view.findViewById(it) }
        suggestionButtons.forEachIndexed { index, button ->
            button.text = SampleSuggestions.textFor(index)
            button.setOnClickListener { insertAndReturn(index) }
        }
        view.findViewById<Button>(R.id.back_to_keyboard)
            .setOnClickListener { returnToPreviousKeyboard() }
        keepAboveNavigationBar(view)
        return view
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val allowed = FieldGuard.blockReason(info.inputType, info.imeOptions, info.hintText) == null
        status?.visibility = if (allowed) View.GONE else View.VISIBLE
        suggestionButtons.forEach { it.isEnabled = allowed }
    }

    // The panel is small, so it never takes over the screen in landscape.
    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun insertAndReturn(index: Int) {
        val info = currentInputEditorInfo ?: return
        if (FieldGuard.blockReason(info.inputType, info.imeOptions, info.hintText) != null) return
        val text = SampleSuggestions.textFor(index) ?: return
        val connection = currentInputConnection ?: return
        connection.commitText(text, 1)
        returnToPreviousKeyboard()
    }

    private fun returnToPreviousKeyboard() {
        // Falls back to the system keyboard picker if there is no previous keyboard.
        if (!switchToPreviousInputMethod()) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
    }

    // Keyboards draw edge to edge on recent Android versions; keep the buttons
    // clear of the navigation bar.
    private fun keepAboveNavigationBar(view: View) {
        val basePadding = view.paddingBottom
        view.setOnApplyWindowInsetsListener { v, insets ->
            val navigationBar = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, basePadding + navigationBar)
            insets
        }
    }
}
