package app.parlance.feature.assist

import android.annotation.SuppressLint
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The floating bubble over other apps (Android's "Appear on top" permission), ported from the
 * prototype (`prototypes/assist-capture`).
 * Tap it: take pictures while he scrolls, until he taps it again (see [BubblePictures]); it's gold and
 * counts them meanwhile. Touch and hold it: choose the chat area (issue #61), or forget the pictures.
 * Drag it: it settles on the nearer edge. Drop it on the ✕ that appears at the bottom: it hides. Every
 * fold, unfold, rotation or display-size change puts it back fully on screen, on the same edge at the
 * same relative height. Main thread only.
 */
@SuppressLint("StaticFieldLeak") // Holds the app's own overlay window context, never an activity.
object BubbleController {
    internal const val BUBBLE_DP = 56
    internal const val OUTLINE_DP = 2
    private const val EDGE_MARGIN_DP = 8
    private const val TARGET_DP = 72
    private const val TARGET_BOTTOM_DP = 40
    internal const val IDLE_ALPHA = 0.9f
    internal const val BUSY_ALPHA = 0.5f
    private const val TARGET_ALPHA = 0.8f
    private const val LETTER_SP = 22f
    private const val DONE_DP = 13f

    /** The number, compared with the word under it. */
    private const val NUMBER_SIZE = 1.4f
    private const val SETTLE_DELAY_MS = 400L

    private val main = Handler(Looper.getMainLooper())
    private val repositionLater = Runnable { reposition() }
    private var windowContext: Context? = null
    private var windowManager: WindowManager? = null
    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var target: View? = null
    private var targetBox: Box? = null
    private var dragArea: Box? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var configCallbacks: ComponentCallbacks? = null
    private var spot = BubblePlacement.Spot(BubblePlacement.Side.RIGHT, 0.35)
    private var dragging = false
    private var hiddenForCapture = false
    private var parlanceInFront = false

    val isShowing: Boolean get() = bubble != null

    /** Shows the bubble. Returns false if "Appear on top" isn't allowed. */
    fun show(context: Context): Boolean {
        if (bubble != null) return true
        if (!Settings.canDrawOverlays(context)) return false
        BubblePrefs.setHidden(context, false)
        val ctx = ScreenAreas.overlayContext(context)
        val wm = ctx.getSystemService(WindowManager::class.java)
        val view = createBubble(ctx)
        val params = overlayParams(touchable = true)
        windowContext = ctx
        windowManager = wm
        bubble = view
        bubbleParams = params
        updateVisibility()
        placeBubble()
        try {
            wm.addView(view, params)
        } catch (e: RuntimeException) {
            // The permission was withdrawn a moment ago, or the display went away.
            clearState()
            return false
        }
        listenForScreenChanges(ctx)
        return true
    }

    /** Shows the bubble unless the owner turned it off. */
    fun showIfWanted(context: Context) {
        if (!BubblePrefs.isHidden(context)) show(context)
    }

    fun hideByUser(context: Context) {
        BubblePrefs.setHidden(context, true)
        BubblePictures.cancel()
        remove()
    }

    fun setBusy(busy: Boolean) {
        val view = bubble ?: return
        view.showLetter(if (busy) R.string.assist_bubble_busy else R.string.assist_bubble_letter)
        view.alpha = if (busy) BUSY_ALPHA else IDLE_ALPHA
    }

    /** The bubble is taking pictures, [count] so far: gold, with the number above Done. */
    fun setTaking(count: Int) {
        bubble?.showTaking(count)
    }

    private fun TextView.showLetter(letter: Int) {
        val style = bubbleStyle(context)
        setText(letter)
        textSize = LETTER_SP
        setTextColor(style.letterColor)
        (background as? GradientDrawable)?.setColor(style.fillColor)
        contentDescription = context.getString(R.string.assist_bubble_description)
    }

    internal fun TextView.showTaking(count: Int) {
        val style = bubbleStyle(context)
        val number = count.toString()
        text = SpannableString("$number\n${context.getString(R.string.assist_bubble_done)}").apply {
            setSpan(RelativeSizeSpan(NUMBER_SIZE), 0, number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // Fixed in size, like the bubble, so it always fits. TalkBack reads the description instead.
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, DONE_DP)
        // The other way round from its usual look, so it's clear that it's on.
        setTextColor(style.fillColor)
        (background as? GradientDrawable)?.setColor(style.outlineColor)
        alpha = IDLE_ALPHA
        contentDescription = context.resources.getQuantityString(R.plurals.assist_bubble_taking, count, count)
    }

    /** Hides the bubble while a screenshot is taken, so it isn't in the picture. */
    fun setHiddenForCapture(hidden: Boolean) {
        hiddenForCapture = hidden
        updateVisibility()
    }

    /** Parlance itself fills the screen: there's nothing to read there, and the bubble would only cover its buttons. */
    fun setParlanceInFront(inFront: Boolean) {
        // He came here instead of placing the frame, which would lie over Parlance's own screen.
        if (inFront && !parlanceInFront) ChatAreaEditor.cancel()
        parlanceInFront = inFront
        updateVisibility()
    }

    /** The bubble is there, but out of sight for now. */
    val isOutOfTheWay: Boolean get() = hiddenForCapture || parlanceInFront

    private fun updateVisibility() {
        bubble?.visibility = if (isOutOfTheWay) View.INVISIBLE else View.VISIBLE
    }

    private fun remove() {
        hideTarget()
        val wm = windowManager
        bubble?.let { view -> ignoringWindowErrors { wm?.removeView(view) } }
        val ctx = windowContext
        displayListener?.let { ctx?.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(it) }
        configCallbacks?.let { ctx?.unregisterComponentCallbacks(it) }
        clearState()
    }

    private fun clearState() {
        main.removeCallbacks(repositionLater)
        windowContext = null
        windowManager = null
        bubble = null
        bubbleParams = null
        displayListener = null
        configCallbacks = null
        dragging = false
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
        // The window context's own configuration (Android 12+: the overlay's display) changes
        // after a fold, unfold or rotation; earlier versions report the app's configuration.
        val callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = screenChanged()

            @Deprecated("Required by ComponentCallbacks; not used.")
            override fun onLowMemory() = Unit
        }
        ctx.registerComponentCallbacks(callbacks)
        configCallbacks = callbacks
    }

    private fun screenChanged() {
        reposition()
        // The new size can reach the window context a moment after the display changes.
        main.removeCallbacks(repositionLater)
        main.postDelayed(repositionLater, SETTLE_DELAY_MS)
    }

    private fun reposition() {
        val view = bubble ?: return
        if (dragging) {
            dragging = false
            hideTarget()
        }
        placeBubble()
        ignoringWindowErrors { windowManager?.updateViewLayout(view, bubbleParams) }
    }

    private fun placeBubble() {
        val ctx = windowContext ?: return
        val params = bubbleParams ?: return
        val density = ctx.resources.displayMetrics.density
        val size = (BUBBLE_DP * density).roundToInt()
        val margin = (EDGE_MARGIN_DP * density).roundToInt()
        val position = BubblePlacement.place(spot, size, size, ScreenAreas.safeArea(ctx), margin)
        params.width = size
        params.height = size
        params.x = position.x
        params.y = position.y
        val style = bubbleStyle(ctx)
        (bubble?.background as? GradientDrawable)?.setStroke(style.outlineWidthPx, style.outlineColor)
    }

    internal data class BubbleStyle(
        val fillColor: Int,
        val outlineColor: Int,
        val outlineWidthPx: Int,
        val letterColor: Int,
    )

    internal fun bubbleStyle(ctx: Context): BubbleStyle {
        val density = ctx.resources.displayMetrics.density
        return BubbleStyle(
            fillColor = ctx.getColor(R.color.assist_bubble),
            outlineColor = ctx.getColor(R.color.assist_bubble_outline),
            outlineWidthPx = maxOf(1, (OUTLINE_DP * density).roundToInt()),
            letterColor = ctx.getColor(R.color.assist_bubble_outline),
        )
    }

    @SuppressLint("ClickableViewAccessibility") // Taps call performClick() in DragHandler.
    internal fun createBubble(ctx: Context): TextView {
        val style = bubbleStyle(ctx)
        return TextView(ctx).apply {
            setText(R.string.assist_bubble_letter)
            gravity = Gravity.CENTER
            setTextColor(style.letterColor)
            textSize = LETTER_SP
            includeFontPadding = false
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(style.fillColor)
                setStroke(style.outlineWidthPx, style.outlineColor)
            }
            alpha = IDLE_ALPHA
            contentDescription = ctx.getString(R.string.assist_bubble_description)
            setOnClickListener { AssistReader.readFromBubble(ctx) }
            // Also TalkBack's double-tap and hold.
            setOnLongClickListener {
                AssistReader.adjustFromBubble(ctx)
                true
            }
            setOnTouchListener(DragHandler())
        }
    }

    private class DragHandler : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var held = false
        private var touched: View? = null
        private val hold = Runnable {
            val view = touched
            if (view != null && !dragging) {
                held = true
                view.performLongClick()
            }
        }

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = bubbleParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    held = false
                    touched = view
                    main.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (held) return true
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && hypot(dx, dy) > ViewConfiguration.get(view.context).scaledTouchSlop) {
                        main.removeCallbacks(hold)
                        dragging = true
                        dragArea = windowContext?.let { ScreenAreas.safeArea(it) }
                        showTarget()
                    }
                    if (dragging) moveTo(view, startX + dx.roundToInt(), startY + dy.roundToInt())
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(hold)
                    touched = null
                    when {
                        dragging -> drop(view)
                        !held -> view.performClick()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    touched = null
                    if (dragging) settle()
                }
            }
            return true
        }
    }

    private fun moveTo(view: View, x: Int, y: Int) {
        val params = bubbleParams ?: return
        val area = dragArea ?: return
        val position = BubblePlacement.clamp(x, y, params.width, params.height, area)
        params.x = position.x
        params.y = position.y
        ignoringWindowErrors { windowManager?.updateViewLayout(view, params) }
        val over = isOverTarget()
        target?.scaleX = if (over) 1.25f else 1f
        target?.scaleY = if (over) 1.25f else 1f
    }

    private fun drop(view: View) {
        if (isOverTarget()) {
            dragging = false
            hideByUser(view.context)
            Toast.makeText(view.context.applicationContext, R.string.assist_bubble_hidden_toast, Toast.LENGTH_LONG).show()
        } else {
            settle()
        }
    }

    private fun settle() {
        dragging = false
        hideTarget()
        val ctx = windowContext ?: return
        val params = bubbleParams ?: return
        spot = BubblePlacement.dock(params.x, params.y, params.width, params.height, ScreenAreas.safeArea(ctx))
        reposition()
    }

    private fun showTarget() {
        if (target != null) return
        val ctx = windowContext ?: return
        val wm = windowManager ?: return
        val area = dragArea ?: return
        val density = ctx.resources.displayMetrics.density
        val size = (TARGET_DP * density).roundToInt()
        val box = BubblePlacement.dismissTarget(area, size, (TARGET_BOTTOM_DP * density).roundToInt())
        val view = TextView(ctx).apply {
            setText(R.string.assist_dismiss_target)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 26f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ctx.getColor(R.color.assist_dismiss_target))
            }
            contentDescription = ctx.getString(R.string.assist_dismiss_target_description)
        }
        val params = overlayParams(touchable = false).apply {
            width = size
            height = size
            x = box.left
            y = box.top
            // Kept see-through: Android blocks touches under opaque windows that ignore touches.
            alpha = TARGET_ALPHA
        }
        ignoringWindowErrors {
            wm.addView(view, params)
            target = view
            targetBox = box
        }
    }

    private fun hideTarget() {
        target?.let { view -> ignoringWindowErrors { windowManager?.removeView(view) } }
        target = null
        targetBox = null
    }

    private fun isOverTarget(): Boolean {
        val box = targetBox ?: return false
        val params = bubbleParams ?: return false
        val bubbleBox = Box(params.x, params.y, params.x + params.width, params.y + params.height)
        return BubblePlacement.isOverTarget(bubbleBox, box)
    }

    /** Window calls fail if the overlay was just removed or "Appear on top" was just turned off. */
    private fun ignoringWindowErrors(windowCall: () -> Unit) {
        try {
            windowCall()
        } catch (e: RuntimeException) {
            // Nothing to do: the window is already gone.
        }
    }

    private fun overlayParams(touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Absolute screen coordinates, worked out by BubblePlacement.
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
    }
}
