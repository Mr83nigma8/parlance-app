package app.parlance.prototype.assist

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors

/** Runs a reading when the bubble is tapped, then shows the result panel. */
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
            show(app, CaptureResult(ResultHolder.newId(), ReadMethod.ACCESSIBILITY, emptyList(), ReadStatus.SCREEN_READER_OFF))
            return
        }
        busy = true
        BubbleController.setBusy(true)
        val id = ResultHolder.newId()
        val rtl = Locales.isRtl()
        val started = SystemClock.elapsedRealtime()
        worker.execute {
            val result = try {
                val reading = service.readFocusedChat(rtl)
                val elapsed = SystemClock.elapsedRealtime() - started
                if (reading == null) {
                    CaptureResult(id, ReadMethod.ACCESSIBILITY, emptyList(), ReadStatus.NO_WINDOW, elapsedMillis = elapsed)
                } else {
                    CaptureResult(id, ReadMethod.ACCESSIBILITY, reading.second.lines, ReadStatus.OK, reading.first, elapsed)
                }
            } catch (e: RuntimeException) {
                // Only the kind of error is kept, never any text.
                CaptureResult(id, ReadMethod.ACCESSIBILITY, emptyList(), ReadStatus.FAILED, problem = e.javaClass.simpleName)
            }
            main.post {
                busy = false
                BubbleController.setBusy(false)
                show(app, result)
            }
        }
    }

    /** Keeps [result] in memory and opens the panel that shows it. */
    fun show(context: Context, result: CaptureResult) {
        ResultHolder.publish(result)
        ResultActivity.open(context, result.id)
    }
}
