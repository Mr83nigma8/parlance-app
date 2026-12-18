package app.parlance.feature.assist

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.feature.assist.di.AssistDependencies
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.Executors

/** Opens Parlance's reply screen for the conversation waiting in the hand-off. The app provides it. */
fun interface ReplyScreenLauncher {
    fun open(context: Context)
}

/**
 * Runs a reading when the bubble is tapped, then opens the reply screen with what was read. The
 * conversation travels through the app's in-memory [app.parlance.core.common.ConversationHandoff],
 * never through an Intent. When screen reading finds nothing, it falls back to one screenshot.
 */
object AssistReader {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var busy = false

    /** Reads the screen with the accessibility service. Call on the main thread. */
    fun readFromBubble(context: Context) {
        if (busy) return
        val app = context.applicationContext
        val service = AssistAccessibilityService.current
        if (service == null) {
            follow(app, CaptureFlow.afterScreenReading(ScreenReading.ReaderOff))
            return
        }
        busy = true
        BubbleController.setBusy(true)
        val rtl = Locales.isRtl()
        worker.execute {
            val reading = try {
                service.readFocusedChat(rtl)?.let { ScreenReading.Found(it.second.lines) } ?: ScreenReading.NoOtherApp
            } catch (e: RuntimeException) {
                // Only the kind of reading is kept, never the error's text.
                ScreenReading.Failed
            }
            main.post {
                busy = false
                BubbleController.setBusy(false)
                follow(app, CaptureFlow.afterScreenReading(reading))
            }
        }
    }

    /**
     * Asks Android's own screen-sharing question, then reads one screenshot ([ScreenCaptureService]).
     * Callers must have left the screen first, so only the chat app is in the picture.
     */
    fun readFromScreenshot(context: Context) {
        context.startActivity(
            Intent(context, ScreenshotConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** A screenshot was read: [lines] is what text recognition found, or null if reading it failed. */
    fun screenshotRead(context: Context, lines: List<ChatLine>?) {
        val conversation = lines?.let { CaptureFlow.conversationOf(it, CaptureMethod.SCREENSHOT) }
        if (conversation == null) {
            toast(context, R.string.assist_screenshot_found_nothing)
        } else {
            openReplyScreen(context, conversation)
        }
    }

    private fun follow(context: Context, next: NextStep) {
        when (next) {
            is NextStep.Reply -> openReplyScreen(context, next.conversation)
            NextStep.TryScreenshot -> readFromScreenshot(context)
            NextStep.NoChatOnScreen -> toast(context, R.string.assist_no_chat_on_screen)
        }
    }

    private fun openReplyScreen(context: Context, conversation: CapturedConversation) {
        val dependencies = EntryPointAccessors.fromApplication(context.applicationContext, AssistDependencies::class.java)
        dependencies.conversationHandoff().offer(conversation)
        dependencies.replyScreenLauncher().open(context.applicationContext)
    }

    private fun toast(context: Context, message: Int) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
    }
}
