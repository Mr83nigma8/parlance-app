package app.parlance.feature.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.text.method.ScrollingMovementMethod
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** What Parlance Keyboard's panel shows. [toString] never includes the reply. */
sealed interface PanelState {
    /**
     * A reply is waiting and this box accepts it: the [number]th of [count]. [notTaken]: the app didn't
     * take it last time.
     */
    class Ready(val reply: String, val notTaken: Boolean = false, val number: Int = 1, val count: Int = 1) : PanelState {
        override fun toString(): String = "Ready($number of $count, notTaken=$notTaken)"
    }

    /** The reply went into the box and the phone is switching back to the owner's keyboard. */
    data object Inserted : PanelState

    /** Parlance Keyboard refuses this box: the panel says why in one line and offers the way back. */
    data class Refused(val reason: BlockReason) : PanelState

    /** No reply is waiting, or the one that was waiting expired. */
    data object NoReply : PanelState
}

/**
 * The keyboard's panel, built from res/layout/keyboard_panel.xml: one line about what's possible in
 * this box, the chosen reply, Insert reply, and Back to my keyboard. It keeps clear of the
 * navigation bar, and its column is never wider than 600 dp, so it reads well on the Galaxy Z
 * Fold8's cover and inner screens.
 */
class KeyboardPanel private constructor(val root: View) {

    private val message: TextView = root.findViewById(R.id.keyboard_message)
    private val reply: TextView = root.findViewById(R.id.keyboard_reply)
    private val insert: Button = root.findViewById(R.id.keyboard_insert)
    private val next: Button = root.findViewById(R.id.keyboard_next)
    private val back: Button = root.findViewById(R.id.keyboard_back)

    /** What the panel shows now. */
    var state: PanelState = PanelState.NoReply
        private set

    fun show(state: PanelState) {
        this.state = state
        message.setText(messageFor(state))
        message.setTextColor(
            root.context.getColor(if (state is PanelState.Refused) R.color.keyboard_warning else R.color.keyboard_text),
        )
        if (state is PanelState.Ready) {
            reply.text = state.reply
            reply.scrollTo(0, 0)
            reply.visibility = View.VISIBLE
            insert.visibility = View.VISIBLE
            next.text = root.resources.getString(R.string.keyboard_next, state.number, state.count)
            next.visibility = if (state.count > 1) View.VISIBLE else View.GONE
        } else {
            forgetReply()
            insert.visibility = View.GONE
            next.visibility = View.GONE
        }
        back.visibility = View.VISIBLE
    }

    /** Takes the reply's text off the panel, for example when the keyboard closes. */
    fun forgetReply() {
        reply.text = ""
        reply.visibility = View.GONE
    }

    companion object {
        /** Builds the panel. Its buttons call [onInsert], [onBack] and [onNext]. */
        // A keyboard's panel has no parent until Android puts it in the keyboard's window.
        @SuppressLint("InflateParams")
        fun inflate(inflater: LayoutInflater, onInsert: () -> Unit, onBack: () -> Unit, onNext: () -> Unit = {}): KeyboardPanel {
            val panel = KeyboardPanel(inflater.inflate(R.layout.keyboard_panel, null))
            panel.reply.movementMethod = ScrollingMovementMethod()
            panel.insert.setOnClickListener { onInsert() }
            panel.back.setOnClickListener { onBack() }
            panel.next.setOnClickListener { onNext() }
            keepAboveNavigationBar(panel.root)
            panel.show(PanelState.NoReply)
            return panel
        }

        private fun messageFor(state: PanelState): Int = when (state) {
            is PanelState.Ready -> when {
                state.notTaken -> R.string.keyboard_not_taken
                state.count > 1 -> R.string.keyboard_ready_ideas
                else -> R.string.keyboard_ready
            }
            PanelState.Inserted -> R.string.keyboard_inserted
            PanelState.NoReply -> R.string.keyboard_no_reply
            is PanelState.Refused -> when (state.reason) {
                BlockReason.NO_TEXT_FIELD -> R.string.keyboard_refused_no_text_box
                BlockReason.PASSWORD -> R.string.keyboard_refused_password
                BlockReason.ONE_TIME_CODE -> R.string.keyboard_refused_code
                BlockReason.NUMBER_ONLY -> R.string.keyboard_refused_number
                BlockReason.PRIVATE_FIELD -> R.string.keyboard_refused_private
                BlockReason.APP_NOT_ALLOWED -> R.string.keyboard_refused_app
                BlockReason.CHECKING_APP -> R.string.keyboard_checking_app
            }
        }

        // Keyboards draw edge to edge on recent Android versions: keep the buttons clear of the
        // navigation bar (as in the prototype, which the owner checked on his phone).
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
}

/**
 * A vertical column that is never wider than 600 dp (`keyboard_panel_max_width`), so the panel's
 * text and buttons don't stretch across the inner screen. The panel centers it.
 */
class PanelColumn @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private val maxWidth = resources.getDimensionPixelSize(R.dimen.keyboard_panel_max_width)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val capped = if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && available > maxWidth) {
            MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY)
        } else {
            widthMeasureSpec
        }
        super.onMeasure(capped, heightMeasureSpec)
    }
}
