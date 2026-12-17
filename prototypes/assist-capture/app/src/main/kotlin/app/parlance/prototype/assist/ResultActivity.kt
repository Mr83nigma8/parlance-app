package app.parlance.prototype.assist

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The result panel: the lines that were read in screen order, who probably sent each one
 * (tap to change), and how they were read. One column on the cover screen, two panes on
 * wider windows (res/layout-w600dp). The reading lives only in [ResultHolder]: folding or
 * rotating rebuilds this screen from memory, and closing it forgets the reading.
 */
class ResultActivity : Activity() {

    private var resultId = 0L
    private lateinit var lines: LinearLayout
    private lateinit var showLeftOut: CompoundButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_result)
        SystemBars.pad(findViewById(R.id.root))
        keepOutOfRecentsPictures()
        resultId = intent.getLongExtra(EXTRA_ID, 0L)
        lines = findViewById(R.id.lines)
        showLeftOut = findViewById(R.id.show_left_out)
        showLeftOut.setOnCheckedChangeListener { _, _ -> render() }
        findViewById<Button>(R.id.read_screenshot).setOnClickListener { readFromScreenshot() }
        findViewById<Button>(R.id.hide_bubble).setOnClickListener {
            BubbleController.hideByUser(this)
            render()
        }
        findViewById<Button>(R.id.done).setOnClickListener { finish() }
        render()
    }

    override fun onDestroy() {
        // Closing forgets the reading; a fold, unfold or rotation (a recreate) keeps it.
        if (isFinishing) ResultHolder.forget(resultId)
        super.onDestroy()
    }

    private fun keepOutOfRecentsPictures() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android keeps recent-apps pictures on disk; the chat must never end up there.
            try {
                setRecentsScreenshotEnabled(false)
            } catch (e: RuntimeException) {
                // Not available in the JVM layout tests; on a phone this always works.
            }
        }
    }

    private fun render() {
        val result = ResultHolder.get(resultId)
        val summary = findViewById<TextView>(R.id.summary)
        val status = findViewById<TextView>(R.id.status)
        val screenshot = findViewById<Button>(R.id.read_screenshot)
        findViewById<View>(R.id.hide_bubble).visibility = if (BubbleController.isShowing) View.VISIBLE else View.GONE
        lines.removeAllViews()
        if (result == null) {
            summary.setText(R.string.result_forgotten)
            status.visibility = View.GONE
            screenshot.visibility = View.GONE
            showLeftOut.visibility = View.GONE
            return
        }
        summary.text = summaryOf(result)
        status.text = statusOf(result)
        status.visibility = View.VISIBLE
        val canRetake = result.method == ReadMethod.ACCESSIBILITY || result.method == ReadMethod.SCREENSHOT
        screenshot.visibility = if (canRetake) View.VISIBLE else View.GONE
        screenshot.setText(
            if (result.method == ReadMethod.SCREENSHOT) R.string.read_screenshot_again else R.string.read_screenshot_instead,
        )
        val leftOut = result.lines.count { it.kind != LineKind.MESSAGE }
        showLeftOut.text = getString(R.string.show_left_out, leftOut)
        showLeftOut.visibility = if (leftOut > 0) View.VISIBLE else View.GONE
        result.lines.forEachIndexed { index, line ->
            if (line.kind == LineKind.MESSAGE) {
                lines.addView(messageRow(index, line))
            } else if (showLeftOut.isChecked) {
                lines.addView(leftOutRow(line))
            }
        }
    }

    private fun summaryOf(result: CaptureResult): String {
        val method = getString(
            when (result.method) {
                ReadMethod.ACCESSIBILITY -> R.string.method_accessibility
                ReadMethod.SCREENSHOT -> R.string.method_screenshot
                ReadMethod.SHARED_TEXT -> R.string.method_shared_text
                ReadMethod.SHARED_IMAGE -> R.string.method_shared_image
            },
        )
        val source = result.sourcePackage ?: getString(R.string.source_none)
        return getString(R.string.result_summary, method, source, result.messages.size, result.elapsedMillis)
    }

    private fun statusOf(result: CaptureResult): String = when (result.status) {
        ReadStatus.SCREEN_READER_OFF -> getString(R.string.status_reader_off)
        ReadStatus.NO_WINDOW -> getString(R.string.status_no_window)
        ReadStatus.FAILED -> getString(R.string.status_failed, result.problem ?: "?")
        ReadStatus.OK -> getString(if (result.messages.isEmpty()) R.string.status_no_chat else R.string.status_found)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun messageRow(index: Int, line: ChatLine): View {
        val fill = getColor(colorOf(line.sender))
        val corner = dp(16).toFloat()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = corner
                setColor(fill)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { changeSender(index) }
        }
        row.addView(
            TextView(this).apply {
                text = senderLabel(line)
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(getColor(R.color.panel_text_secondary))
            },
        )
        row.addView(
            TextView(this).apply {
                text = line.text
                textSize = 16f
                setTextColor(getColor(R.color.panel_text))
            },
        )
        // Chat-style: your messages on the right, theirs on the left, unsure ones centered.
        row.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            topMargin = dp(8)
            when (line.sender) {
                Sender.ME -> {
                    gravity = Gravity.END
                    marginStart = dp(48)
                }
                Sender.THEM -> {
                    gravity = Gravity.START
                    marginEnd = dp(48)
                }
                Sender.UNKNOWN -> {
                    gravity = Gravity.CENTER_HORIZONTAL
                    marginStart = dp(24)
                    marginEnd = dp(24)
                }
            }
        }
        return row
    }

    private fun leftOutRow(line: ChatLine): View = TextView(this).apply {
        val label = if (line.kind == LineKind.OUTSIDE) R.string.left_out_outside else R.string.left_out_label
        text = getString(label, line.text)
        textSize = 13f
        setTextColor(getColor(R.color.panel_text_secondary))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
    }

    private fun colorOf(sender: Sender): Int = when (sender) {
        Sender.ME -> R.color.bubble_me
        Sender.THEM -> R.color.bubble_them
        Sender.UNKNOWN -> R.color.bubble_unknown
    }

    private fun senderLabel(line: ChatLine): String {
        val who = getString(
            when (line.sender) {
                Sender.ME -> R.string.sender_me
                Sender.THEM -> R.string.sender_them
                Sender.UNKNOWN -> R.string.sender_unknown
            },
        )
        return when (line.basis) {
            SenderBasis.GUESS ->
                if (line.sender == Sender.UNKNOWN) getString(R.string.sender_unknown_guess) else getString(R.string.sender_guess, who)
            SenderBasis.LABEL -> getString(R.string.sender_from_text, who)
            SenderBasis.CHOSEN -> getString(R.string.sender_chosen, who)
        }
    }

    /** Tapping a message cycles its sender: Them, Me, not sure. */
    private fun changeSender(index: Int) {
        ResultHolder.update(resultId) { result ->
            val next = when (result.lines[index].sender) {
                Sender.THEM -> Sender.ME
                Sender.ME -> Sender.UNKNOWN
                Sender.UNKNOWN -> Sender.THEM
            }
            result.withSender(index, next)
        }
        render()
    }

    private fun readFromScreenshot() {
        // This panel closes first, so only the other app is on screen for the picture.
        startActivity(Intent(this, ScreenshotConsentActivity::class.java))
        finish()
    }

    companion object {
        internal const val EXTRA_ID = "app.parlance.prototype.assist.RESULT_ID"

        fun open(context: Context, id: Long) {
            context.startActivity(
                Intent(context, ResultActivity::class.java)
                    .putExtra(EXTRA_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
    }
}
