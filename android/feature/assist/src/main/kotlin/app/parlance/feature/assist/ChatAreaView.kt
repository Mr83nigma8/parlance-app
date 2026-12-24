package app.parlance.feature.assist

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * What the chat-area frame shows (issue #61): the screen dimmed around a see-through frame with a
 * bright border, big round handles on its corners and grips on its sides, and Cancel, Whole screen
 * and Done in a bar that stays clear of the frame. Drag a corner or side to resize, or inside to move
 * it. Plain Android views, like the bubble. Every position is in screen pixels.
 */
@SuppressLint("ViewConstructor") // Made in code only, with its actions.
internal class ChatAreaView(context: Context, private val actions: Actions) : FrameLayout(context) {

    /** What the owner does with the frame. */
    interface Actions {
        fun onDone()

        fun onWholeScreen()

        fun onCancel()

        /** Any touch: the frame is in use. */
        fun onTouched()
    }

    private val density = resources.displayMetrics.density
    private val accent = context.getColor(R.color.assist_frame_accent)
    private val scrimPaint = Paint().apply { color = context.getColor(R.color.assist_frame_scrim) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(BORDER_DP).toFloat()
        color = accent
    }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val handleRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(BORDER_DP).toFloat()
        color = accent
    }
    private val origin = IntArray(2)

    /** The smallest the frame gets across, in pixels. */
    val minSize: Int = dp(MIN_FRAME_DP)

    /** How far from a corner or side a touch still grabs it, in pixels: a big target for a thumb. */
    val reach: Int = dp(HANDLE_REACH_DP)
    private val gap = dp(BAR_GAP_DP)

    /** The frame now, in screen pixels. */
    var frame: Box = Box(0, 0, 0, 0)
        private set

    /** The usable part of the screen the frame stays inside. */
    var area: Box = Box(0, 0, 0, 0)
        private set
    private var handle: FrameHandle? = null
    private var start: Box = frame
    private var downX = 0f
    private var downY = 0f

    val cancelButton: TextView = button(R.string.assist_frame_cancel, filled = false) { actions.onCancel() }
    val wholeScreenButton: TextView = button(R.string.assist_frame_whole_screen, filled = false) { actions.onWholeScreen() }
    val doneButton: TextView = button(R.string.assist_frame_done, filled = true) { actions.onDone() }
    val bar: LinearLayout = buildBar()

    /** True while the buttons sit at the top of the screen, because the frame reaches the bottom. */
    val barOnTop: Boolean
        get() = (bar.layoutParams as FrameLayout.LayoutParams).gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.TOP

    init {
        setWillNotDraw(false)
        contentDescription = context.getString(R.string.assist_frame_description)
        val barParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        )
        barParams.setMargins(gap, gap, gap, gap)
        addView(bar, barParams)
    }

    /**
     * Shows [frame] (made to fit) on [screen], the whole display, keeping it and the buttons inside
     * [area], the part clear of the status bar, the navigation bar and the camera.
     */
    fun place(screen: Box, area: Box, frame: Box) {
        this.area = area
        this.frame = ChatFrameGeometry.fit(frame, area, minSize)
        setPadding(area.left - screen.left, area.top - screen.top, screen.right - area.right, screen.bottom - area.bottom)
        placeBar()
        invalidate()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        actions.onTouched()
        return super.dispatchTouchEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility") // A tap outside the handles calls performClick().
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.rawX.roundToInt()
        val y = event.rawY.roundToInt()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handle = ChatFrameGeometry.hit(frame, x, y, reach)
                start = frame
                downX = event.rawX
                downY = event.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                val grabbed = handle ?: return true
                val dx = (event.rawX - downX).roundToInt()
                val dy = (event.rawY - downY).roundToInt()
                frame = ChatFrameGeometry.drag(start, grabbed, dx, dy, area, minSize)
                invalidate()
            }
            MotionEvent.ACTION_UP -> if (handle != null) settle() else performClick()
            MotionEvent.ACTION_CANCEL -> if (handle != null) settle()
        }
        // Every touch stays here while the frame is up: the app underneath gets none until Done.
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun settle() {
        handle = null
        placeBar()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        getLocationOnScreen(origin)
        val left = (frame.left - origin[0]).toFloat()
        val top = (frame.top - origin[1]).toFloat()
        val right = (frame.right - origin[0]).toFloat()
        val bottom = (frame.bottom - origin[1]).toFloat()
        val w = width.toFloat()
        val h = height.toFloat()
        // Dim everything outside the frame; the chat inside stays clear.
        canvas.drawRect(0f, 0f, w, top, scrimPaint)
        canvas.drawRect(0f, bottom, w, h, scrimPaint)
        canvas.drawRect(0f, top, left, bottom, scrimPaint)
        canvas.drawRect(right, top, w, bottom, scrimPaint)
        canvas.drawRect(left, top, right, bottom, borderPaint)
        val radius = dp(HANDLE_DP) / 2f
        for ((cx, cy) in listOf(left to top, right to top, left to bottom, right to bottom)) {
            canvas.drawCircle(cx, cy, radius, handleFill)
            canvas.drawCircle(cx, cy, radius, handleRing)
        }
        // Grips in the middle of each side.
        val grip = dp(GRIP_DP) / 2f
        val thick = dp(GRIP_THICKNESS_DP) / 2f
        val midX = (left + right) / 2
        val midY = (top + bottom) / 2
        for ((cx, cy, along) in listOf(Triple(midX, top, true), Triple(midX, bottom, true), Triple(left, midY, false), Triple(right, midY, false))) {
            val halfW = if (along) grip else thick
            val halfH = if (along) thick else grip
            canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, thick, thick, handleFill)
            canvas.drawRoundRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH, thick, thick, handleRing)
        }
    }

    /** The buttons go wherever the frame isn't: at the bottom, or at the top when the frame reaches the bottom. */
    private fun placeBar() {
        val barHeight = bar.height.takeIf { it > 0 } ?: dp(ESTIMATED_BAR_DP)
        val gravity = (if (ChatFrameGeometry.barOnTop(frame, area, barHeight, gap)) Gravity.TOP else Gravity.BOTTOM) or
            Gravity.CENTER_HORIZONTAL
        val params = bar.layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.gravity != gravity) {
            params.gravity = gravity
            bar.layoutParams = params
        }
    }

    private fun buildBar(): LinearLayout {
        val hint = TextView(context).apply {
            setText(R.string.assist_frame_hint)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(context.getColor(R.color.assist_frame_text))
            maxWidth = dp(MAX_HINT_DP)
        }
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            for (button in listOf(cancelButton, wholeScreenButton, doneButton)) {
                addView(
                    button,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(dp(4), dp(8), dp(4), 0)
                    },
                )
            }
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(context.getColor(R.color.assist_frame_bar))
            }
            addView(hint)
            addView(buttons)
        }
    }

    private fun button(text: Int, filled: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        setText(text)
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minHeight = dp(BUTTON_HEIGHT_DP)
        minWidth = dp(BUTTON_MIN_WIDTH_DP)
        setPadding(dp(16), 0, dp(16), 0)
        setTextColor(if (filled) context.getColor(R.color.assist_bubble) else accent)
        background = GradientDrawable().apply {
            cornerRadius = dp(BUTTON_HEIGHT_DP / 2).toFloat()
            if (filled) {
                setColor(accent)
            } else {
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), accent)
            }
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int): Int = (value * density).roundToInt()

    private companion object {
        const val MIN_FRAME_DP = 96
        const val HANDLE_REACH_DP = 36
        const val HANDLE_DP = 28
        const val GRIP_DP = 40
        const val GRIP_THICKNESS_DP = 10
        const val BORDER_DP = 3
        const val BAR_GAP_DP = 12
        const val ESTIMATED_BAR_DP = 120
        const val BUTTON_HEIGHT_DP = 48
        const val BUTTON_MIN_WIDTH_DP = 72
        const val MAX_HINT_DP = 420
    }
}
