package app.parlance.feature.assist

import android.annotation.SuppressLint
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import app.parlance.core.common.ChatSource

/**
 * The chat-area frame over another app (issue #61). It shows the first time the bubble is tapped
 * in an app or on a website, when the bubble is touched and held, and from the reply screen's
 * **Adjust chat area**. The owner drags it to cover only the conversation and taps **Done**, and
 * Parlance remembers it for that app or website on that screen (see [ChatFrameStore]); from then on,
 * screen reading keeps only what's inside it and screenshots are cut down to it.
 *
 * While it shows, it covers the whole screen and takes every touch. Done, Whole screen and Cancel
 * remove its window at once, so it never blocks the app underneath once it's done; if it's left
 * untouched for [IDLE_LIMIT_MS], it closes by itself as if Cancel was tapped. A fold, unfold or
 * rotation switches it to the new screen's own frame. Main thread only.
 */
@SuppressLint("StaticFieldLeak") // Holds the app's own overlay window context, never an activity.
object ChatAreaEditor {

    /** What happens next. */
    interface Listener {
        /** Done or Whole screen: [frame], in screen pixels, is remembered already. */
        fun onDone(frame: Box)

        /** Cancel, or the frame was left untouched: nothing is remembered. */
        fun onCancel()
    }

    /** Three minutes without a touch closes the frame, so a forgotten one never holds the phone. */
    const val IDLE_LIMIT_MS = 3 * 60 * 1000L
    private const val SETTLE_DELAY_MS = 400L

    private val main = Handler(Looper.getMainLooper())
    private val idle = Runnable { cancel() }
    private val relayoutLater = Runnable { relayout() }
    private var windowContext: Context? = null
    private var host: OverlayHost? = null
    private var view: ChatAreaView? = null
    private var params: WindowManager.LayoutParams? = null
    private var source: ChatSource? = null
    private var listener: Listener? = null
    private var screen: ScreenInfo? = null
    private var screenOf: (Context) -> ScreenInfo = ScreenAreas::screen
    private var displayListener: DisplayManager.DisplayListener? = null
    private var configCallbacks: ComponentCallbacks? = null

    /** True while the frame is on screen. */
    val isShowing: Boolean get() = view != null

    /**
     * Shows the frame for [source]: the one remembered for it on this screen, or else [conversation]
     * (where Parlance found the chat by itself) or the middle of the screen. False if "Appear on top"
     * isn't allowed or a frame is already showing.
     */
    fun show(context: Context, source: ChatSource, conversation: Box?, listener: Listener): Boolean {
        if (view != null || !Settings.canDrawOverlays(context)) return false
        val ctx = ScreenAreas.overlayContext(context)
        val shown = open(ctx, WindowManagerHost(ctx.getSystemService(WindowManager::class.java)), source, conversation, listener)
        if (shown) listenForScreenChanges(ctx)
        return shown
    }

    /** Shows the frame in [host]. Separate from [show] so tests can stand in for the window manager. */
    internal fun open(
        ctx: Context,
        host: OverlayHost,
        source: ChatSource,
        conversation: Box?,
        listener: Listener,
        screenOf: (Context) -> ScreenInfo = ScreenAreas::screen,
    ): Boolean {
        if (view != null) return false
        val info = screenOf(ctx)
        val editor = ChatAreaView(ctx, Actions)
        editor.place(info.bounds, info.safeArea, startingFrame(ctx, source, info, conversation, editor.minSize))
        val layout = windowParams(info)
        if (!host.add(editor, layout)) return false
        windowContext = ctx
        this.host = host
        view = editor
        params = layout
        this.source = source
        this.listener = listener
        this.screenOf = screenOf
        screen = info
        main.postDelayed(idle, IDLE_LIMIT_MS)
        return true
    }

    /** Closes the frame as Cancel does. */
    fun cancel() {
        val next = listener
        close()
        next?.onCancel()
    }

    private object Actions : ChatAreaView.Actions {
        override fun onDone() {
            val editor = view ?: return
            finish(editor.frame)
        }

        override fun onWholeScreen() {
            val info = screen ?: return
            finish(info.safeArea)
        }

        override fun onCancel() = cancel()

        override fun onTouched() {
            main.removeCallbacks(idle)
            main.postDelayed(idle, IDLE_LIMIT_MS)
        }
    }

    /** Remembers [frame] for this app or website on this screen, closes, and hands it on. */
    private fun finish(frame: Box) {
        val ctx = windowContext ?: return
        val info = screen ?: return
        val chat = source ?: return
        val next = listener
        FrameRect.of(frame, info.bounds)?.let { ChatFrameStore.remember(ctx, FrameKey.of(chat, info.kind), it) }
        close()
        next?.onDone(frame)
    }

    private fun close() {
        main.removeCallbacks(idle)
        main.removeCallbacks(relayoutLater)
        val ctx = windowContext
        displayListener?.let { ctx?.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(it) }
        configCallbacks?.let { ctx?.unregisterComponentCallbacks(it) }
        view?.let { host?.remove(it) }
        windowContext = null
        host = null
        view = null
        params = null
        source = null
        listener = null
        screen = null
        screenOf = ScreenAreas::screen
        displayListener = null
        configCallbacks = null
    }

    /** The remembered frame for this screen, or where to start. */
    private fun startingFrame(ctx: Context, source: ChatSource, info: ScreenInfo, conversation: Box?, minSize: Int): Box =
        ChatFrameStore.frame(ctx, FrameKey.of(source, info.kind))?.toBox(info.bounds)
            ?: ChatFrameGeometry.startingFrame(info.safeArea, conversation, minSize)

    /** After a fold, unfold or rotation: the new screen's own frame, at the new size. */
    private fun relayout() {
        val ctx = windowContext ?: return
        val editor = view ?: return
        val chat = source ?: return
        val layout = params ?: return
        val info = screenOf(ctx)
        if (info == screen) return
        screen = info
        editor.place(info.bounds, info.safeArea, startingFrame(ctx, chat, info, null, editor.minSize))
        layout.width = info.bounds.width
        layout.height = info.bounds.height
        layout.x = info.bounds.left
        layout.y = info.bounds.top
        host?.update(editor, layout)
    }

    private fun screenChanged() {
        relayout()
        // The new size can reach the window context a moment after the display changes.
        main.removeCallbacks(relayoutLater)
        main.postDelayed(relayoutLater, SETTLE_DELAY_MS)
    }

    private fun listenForScreenChanges(ctx: Context) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit

            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) screenChanged()
            }
        }
        ctx.getSystemService(DisplayManager::class.java).registerDisplayListener(listener, main)
        displayListener = listener
        val callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = screenChanged()

            @Deprecated("Required by ComponentCallbacks; not used.")
            override fun onLowMemory() = Unit
        }
        ctx.registerComponentCallbacks(callbacks)
        configCallbacks = callbacks
    }

    /** The whole display, touchable, never focused: the app keeps its keyboard and focus. */
    private fun windowParams(info: ScreenInfo): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            info.bounds.width,
            info.bounds.height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = info.bounds.left
            y = info.bounds.top
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
}

/** Where overlay windows go: the window manager on the phone, a stand-in in tests. */
internal interface OverlayHost {
    /** Adds [view]; false if Android refused, such as when "Appear on top" was just turned off. */
    fun add(view: View, params: WindowManager.LayoutParams): Boolean

    fun update(view: View, params: WindowManager.LayoutParams)

    fun remove(view: View)
}

/** [OverlayHost] on the phone. Window calls fail if the overlay is already gone; that's ignored. */
internal class WindowManagerHost(private val windowManager: WindowManager) : OverlayHost {
    override fun add(view: View, params: WindowManager.LayoutParams): Boolean =
        try {
            windowManager.addView(view, params)
            true
        } catch (e: RuntimeException) {
            false
        }

    override fun update(view: View, params: WindowManager.LayoutParams) {
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: RuntimeException) {
            // Already gone.
        }
    }

    override fun remove(view: View) {
        try {
            windowManager.removeView(view)
        } catch (e: RuntimeException) {
            // Already gone.
        }
    }
}
