package app.parlance.feature.keyboard

import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import app.parlance.core.common.ReplyHandoff

/** The box Parlance Keyboard is open over: what the app says about it, and the connection to it. */
interface InputTarget {
    /** What the app says about the box, or null when no box is connected. */
    fun editorInfo(): EditorInfo?

    /** The connection to the box, or null when there's none. */
    fun connection(): InputConnection?
}

/** What happened when the owner tapped Insert reply. */
enum class InsertResult {
    /** The reply went into the box, and the phone is switching back to the owner's keyboard. */
    INSERTED,

    /** The box is one Parlance Keyboard refuses (see [FieldGuard]). Nothing was inserted. */
    REFUSED,

    /** No reply was waiting, or it had expired. Nothing was inserted. */
    NO_REPLY,

    /** The app didn't take the reply. It stays waiting until it's used or expires. */
    NOT_TAKEN,
}

/**
 * What Parlance Keyboard does between Android's calls, kept apart from [ParlanceKeyboardService]
 * so tests can drive it: show the panel for a box, insert the chosen reply, and hand the phone
 * back to the owner's keyboard.
 *
 * Privacy: the reply comes only from [handoff], which keeps it in memory for at most 10 minutes.
 * The only call made on the app's box is one `commitText` with the reply: the text already in the
 * box is never read. Nothing is logged, stored or sent anywhere.
 */
class KeyboardSession(
    private val handoff: ReplyHandoff,
    private val target: InputTarget,
    private val keyboardReturn: KeyboardReturn,
    private val appBlock: () -> BlockReason? = { null },
) {
    private var panel: KeyboardPanel? = null

    /** The panel on screen, if Android has asked for one. */
    val currentPanel: KeyboardPanel? get() = panel

    /**
     * Builds the panel. Android asks again when the phone is folded or unfolded with the keyboard
     * open, and [inflater] then has the new screen's size, so the panel fits the screen it's on.
     */
    fun createView(inflater: LayoutInflater): View {
        val panel = KeyboardPanel.inflate(inflater, onInsert = { insert() }, onBack = { returnToKeyboard() }, onNext = { next() })
        this.panel = panel
        return panel.root
    }

    /** The keyboard opened over a box: show what's possible there. */
    fun startView() {
        panel?.show(panelState())
    }

    /** The keyboard closed: the panel lets go of the reply's text. The reply stays waiting. */
    fun finishView() {
        panel?.forgetReply()
    }

    /** Android is closing Parlance Keyboard, usually because the phone switched keyboards. */
    fun close() {
        keyboardReturn.cancel()
        panel = null
    }

    /** The box comes first: no app rule opens a password box. */
    private fun blockReason(): BlockReason? = FieldGuard.blockReason(target.editorInfo()) ?: appBlock()

    /** What the panel should show for the current box. */
    fun panelState(): PanelState {
        blockReason()?.let { return PanelState.Refused(it) }
        return waiting()
    }

    private fun waiting(notTaken: Boolean = false): PanelState {
        val reply = handoff.peek() ?: return PanelState.NoReply
        return PanelState.Ready(reply, notTaken, number = handoff.position + 1, count = handoff.count)
    }

    /** Next idea: shows the next one that's waiting for this chat. Nothing is inserted. */
    fun next() {
        handoff.next()
        startView()
    }

    /**
     * Insert reply: checks the box again, puts the reply in with one `commitText` call, forgets it,
     * and switches back to the owner's keyboard. Nothing is sent: the owner sends the message.
     */
    fun insert(): InsertResult {
        if (blockReason() != null) {
            startView()
            return InsertResult.REFUSED
        }
        val reply = handoff.peek()
        if (reply == null) {
            panel?.show(PanelState.NoReply)
            return InsertResult.NO_REPLY
        }
        val connection = target.connection()
        if (connection == null || !connection.commitText(reply, NEW_CURSOR_AFTER_TEXT)) {
            panel?.show(waiting(notTaken = true))
            return InsertResult.NOT_TAKEN
        }
        handoff.clear()
        panel?.show(PanelState.Inserted)
        keyboardReturn.start()
        return InsertResult.INSERTED
    }

    /** Back to my keyboard, or the end of an insert: the way back described in [KeyboardReturn]. */
    fun returnToKeyboard(): ReturnStep = keyboardReturn.start()

    private companion object {
        /** commitText's cursor position: just after the inserted reply. */
        const val NEW_CURSOR_AFTER_TEXT = 1
    }
}
