package app.parlance.feature.keyboard

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import app.parlance.feature.keyboard.di.KeyboardDependencies
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Parlance Keyboard in visit mode (issue #27). The owner taps Use with Parlance Keyboard under a
 * reply in Parlance, opens the chat, switches to this keyboard and taps Insert reply. The reply
 * goes into the message box (nothing is sent), and the phone switches straight back to the owner's
 * main keyboard ([KeyboardReturn]). Password, code, number-only and private boxes are refused
 * ([FieldGuard]).
 *
 * It runs in Parlance's own process and reads the reply from the same in-memory [ReplyHandoff]
 * the reply screen writes to; if Android has closed Parlance meanwhile, no reply is waiting.
 * Android rebuilds the panel when the phone is folded or unfolded with the keyboard open, so it
 * fits the cover and inner screens. The work itself is in [KeyboardSession], which tests drive.
 *
 * @see app.parlance.core.common.ReplyHandoff
 */
class ParlanceKeyboardService : InputMethodService() {

    private val mainThread = Handler(Looper.getMainLooper())
    private lateinit var keyboardSetup: KeyboardSetup
    private lateinit var session: KeyboardSession
    private lateinit var appRules: KeyboardAppRules
    private val scope = MainScope()
    private var checking: Job? = null

    /** Why this app is off limits. Closed until its rule has been read. */
    private var appBlock: BlockReason? = BlockReason.CHECKING_APP

    override fun onCreate() {
        super.onCreate()
        val dependencies = EntryPointAccessors.fromApplication(this, KeyboardDependencies::class.java)
        keyboardSetup = dependencies.keyboardSetup()
        appRules = dependencies.keyboardAppRules()
        session = KeyboardSession(
            handoff = dependencies.replyHandoff(),
            target = CurrentBox(),
            keyboardReturn = KeyboardReturn(switcher = AndroidSwitcher(), scheduler = MainThreadScheduler()),
            appBlock = { appBlock },
        )
    }

    override fun onCreateInputView(): View = session.createView(layoutInflater)

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        checkApp(info.packageName.orEmpty())
        session.startView()
    }

    private fun checkApp(packageName: String) {
        checking?.cancel()
        appBlock = BlockReason.CHECKING_APP
        checking = scope.launch {
            appBlock = if (appRules.allows(packageName)) null else BlockReason.APP_NOT_ALLOWED
            session.startView()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // A late answer must not bring the reply's text back to a closed panel.
        checking?.cancel()
        session.finishView()
        super.onFinishInputView(finishingInput)
    }

    // The panel is small, so it never takes over the whole screen, even sideways.
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        scope.cancel()
        session.close()
        mainThread.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** The box this keyboard is open over, as Android reports it. */
    private inner class CurrentBox : InputTarget {
        override fun editorInfo(): EditorInfo? = currentInputEditorInfo

        override fun connection(): InputConnection? = currentInputConnection
    }

    /** Android's calls for switching keyboards, made as this keyboard. */
    private inner class AndroidSwitcher : KeyboardSwitcher {
        override fun mainKeyboardId(): String? = keyboardSetup.usableMainKeyboardId()

        override fun switchTo(id: String): Boolean = try {
            switchInputMethod(id)
            true
        } catch (e: RuntimeException) {
            // For example, the keyboard was uninstalled a moment ago: try the next way back.
            false
        }

        override fun switchToPrevious(): Boolean = try {
            switchToPreviousInputMethod()
        } catch (e: RuntimeException) {
            false
        }

        override fun showKeyboardList() {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }

        override fun isStillShowing(): Boolean = isInputViewShown
    }

    /** Runs the way back's checks on the main thread, where Android calls the keyboard. */
    private inner class MainThreadScheduler : Scheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): () -> Unit {
            val runnable = Runnable { action() }
            mainThread.postDelayed(runnable, delayMillis)
            return { mainThread.removeCallbacks(runnable) }
        }
    }
}
