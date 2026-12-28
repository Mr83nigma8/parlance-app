package app.parlance.feature.assist

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.ChatSource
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
 *
 * Chat areas (issue #61): the first time the bubble is tapped in an app or on a website, the
 * [ChatAreaEditor] frame shows first; once the owner taps Done, reading keeps only what's inside it,
 * and from then on every reading there does, without asking. Touching and holding the bubble, or
 * **Adjust chat area** on the reply screen, shows the frame again.
 */
object AssistReader {
    /** The app read last is used for a screenshot of it only this long, like the hand-off's chat. */
    private const val SOURCE_TTL_MS = 10 * 60 * 1000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var busy = false

    /** The app and website read last, in memory only, so a screenshot of it is cut to its chat area. */
    @Volatile
    private var lastSource: ChatSource? = null

    @Volatile
    private var lastSourceAt = 0L

    /**
     * A tap on the bubble: starts taking pictures of the app while he scrolls, or hands them on when it
     * was taking them (see [BubblePictures]). Where that's off or can't work, it reads the words on the
     * screen instead. Call on the main thread.
     */
    fun readFromBubble(context: Context) {
        val app = context.applicationContext
        if (busy || ChatAreaEditor.isShowing || BubblePictures.finish(app)) return
        if (BubblePictures.canTake(app)) {
            BubblePictures.start(app) { read(app, chosenFrame = null) }
        } else {
            read(app, chosenFrame = null)
        }
    }

    /**
     * Touch and hold on the bubble: forgets the pictures it's taking. Otherwise it shows the chat-area
     * frame for the app on screen, then reads the words inside it once the owner taps Done. Call on the
     * main thread.
     */
    fun adjustFromBubble(context: Context) {
        val app = context.applicationContext
        if (BubblePictures.cancel()) return toast(app, R.string.assist_pictures_cancelled)
        if (busy || ChatAreaEditor.isShowing) return
        val service = AssistAccessibilityService.current
        if (service == null) {
            toast(app, R.string.assist_frame_needs_screen_reading)
            return
        }
        start()
        worker.execute {
            val read = try {
                service.readFocusedScreen()
            } catch (e: RuntimeException) {
                null
            }
            main.post {
                stop()
                if (read == null) {
                    toast(app, R.string.assist_no_chat_on_screen)
                } else {
                    remember(read.source)
                    frameThenRead(app, read.source, ChatExtractor.conversationArea(read.root))
                }
            }
        }
    }

    /**
     * **Adjust chat area** on the reply screen: shows the frame for [source] at once, over everything,
     * while the reply screen closes and the chat app comes back under it. False if it can't show.
     */
    fun adjustChatArea(context: Context, source: ChatSource): Boolean {
        if (ChatAreaEditor.isShowing) return true
        remember(source)
        return frameThenRead(context.applicationContext, source, conversation = null)
    }

    private fun read(app: Context, chosenFrame: Box?) {
        if (busy || ChatAreaEditor.isShowing) return
        val service = AssistAccessibilityService.current
        if (service == null) {
            // Nothing was read, so a screenshot isn't cut to an older reading's chat area.
            lastSource = null
            follow(app, CaptureFlow.afterScreenReading(ScreenReading.ReaderOff))
            return
        }
        val screen = ScreenAreas.screen(ScreenAreas.overlayContext(app))
        start()
        val rtl = Locales.isRtl()
        worker.execute {
            val outcome = try {
                readNow(app, service, screen, chosenFrame, rtl)
            } catch (e: RuntimeException) {
                // Only the kind of reading is kept, never the error's text.
                Outcome.Read(ScreenReading.Failed, null)
            }
            main.post {
                stop()
                when (outcome) {
                    is Outcome.NeedsFrame -> frameThenRead(app, outcome.source, outcome.conversation)
                    is Outcome.Read -> follow(app, CaptureFlow.afterScreenReading(outcome.reading, outcome.source))
                }
            }
        }
    }

    /** On the worker thread: the reading, or the first visit to an app or website that needs a frame. */
    private fun readNow(app: Context, service: AssistAccessibilityService, screen: ScreenInfo, chosenFrame: Box?, rtl: Boolean): Outcome {
        val read = service.readFocusedScreen() ?: return Outcome.Read(ScreenReading.NoOtherApp, null)
        remember(read.source)
        val frame = chosenFrame
            ?: ChatFrameStore.frame(app, FrameKey.of(read.source, screen.kind))?.toBox(screen.bounds)
            ?: return Outcome.NeedsFrame(read.source, ChatExtractor.conversationArea(read.root))
        // A frame over the whole screen leaves finding the conversation to Parlance, as before.
        val chatArea = frame.takeUnless { ChatFrameGeometry.coversWhole(it, screen.safeArea) }
        val extraction = ChatExtractor.extract(read.root, rtl, chatArea)
        return Outcome.Read(ScreenReading.Found(extraction.lines), read.source)
    }

    /** Shows the frame for [source]; Done reads inside it. False if it can't show. */
    private fun frameThenRead(app: Context, source: ChatSource, conversation: Box?): Boolean {
        BubbleController.setHiddenForCapture(true)
        val shown = ChatAreaEditor.show(
            app,
            source,
            conversation,
            object : ChatAreaEditor.Listener {
                override fun onDone(frame: Box) {
                    BubbleController.setHiddenForCapture(false)
                    read(app, frame)
                }

                override fun onCancel() {
                    BubbleController.setHiddenForCapture(false)
                }
            },
        )
        if (!shown) BubbleController.setHiddenForCapture(false)
        return shown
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
        val conversation = lines?.let { CaptureFlow.conversationOf(it, CaptureMethod.SCREENSHOT, recentSource()) }
        if (conversation == null) {
            toast(context, R.string.assist_screenshot_found_nothing)
        } else {
            openReplyScreen(context, conversation)
        }
    }

    /**
     * Where to cut a screenshot of [width] by [height] pixels: the chat area remembered for the app read
     * last, if it was read in the last few minutes, or null to read all of it. Main thread.
     */
    internal fun screenshotCrop(context: Context, width: Int, height: Int): Box? {
        val source = recentSource() ?: return null
        // The frame belongs with the bubble, which needs "Appear on top"; so does an overlay window context.
        if (!Settings.canDrawOverlays(context)) return null
        val screen = ScreenAreas.screen(ScreenAreas.overlayContext(context))
        val frame = ChatFrameStore.frame(context, FrameKey.of(source, screen.kind))?.toBox(screen.bounds) ?: return null
        return ChatFrameGeometry.cropFor(frame, screen.bounds, screen.safeArea, width, height)
    }

    private fun remember(source: ChatSource) {
        lastSource = source
        lastSourceAt = SystemClock.elapsedRealtime()
    }

    private fun recentSource(): ChatSource? =
        lastSource?.takeIf { SystemClock.elapsedRealtime() - lastSourceAt <= SOURCE_TTL_MS }

    private fun start() {
        busy = true
        BubbleController.setBusy(true)
    }

    private fun stop() {
        busy = false
        BubbleController.setBusy(false)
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

    /** What a reading on the worker thread came to. In memory only. */
    private sealed interface Outcome {
        class Read(val reading: ScreenReading, val source: ChatSource?) : Outcome

        class NeedsFrame(val source: ChatSource, val conversation: Box?) : Outcome
    }
}
