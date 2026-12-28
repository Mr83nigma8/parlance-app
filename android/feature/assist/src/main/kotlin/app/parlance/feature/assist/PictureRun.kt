package app.parlance.feature.assist

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executor

/** Takes pictures of the app he's using. */
internal interface ScreenCamera {
    /** The pictures show the bubble and any message over the app too, because Android gave the whole screen. */
    val seesOverlays: Boolean

    /** Takes one, off the main thread. [onShot] is called once, off the main thread too. */
    fun take(onShot: (Shot) -> Unit)
}

/** What came of one picture. */
internal sealed interface Shot {
    class Taken(val picture: Bitmap) : Shot

    /** Something else is in front, or Android wants a moment longer between two pictures. */
    data object NotNow : Shot

    /** This app doesn't allow pictures of its screen. */
    data object Protected : Shot

    /** Android doesn't let Parlance Assist take pictures. */
    data object NotAllowed : Shot

    data object Failed : Shot
}

/**
 * Pictures of the app in front, one after another while he scrolls, from his tap on the bubble until
 * the next one. It never starts by itself and always ends: at his tap, when no more pictures fit, after
 * [LONGEST_MS], or when the first ones don't work. Pictures he doesn't come back for are forgotten
 * after [FORGOTTEN_MS]. Main thread only; [worker] does the work.
 */
internal class PictureRun(
    private val camera: ScreenCamera,
    private val stack: PictureStack,
    private val listener: Listener,
    private val worker: Executor,
    private val main: Handler = Handler(Looper.getMainLooper()),
) {
    /** What the bubble shows. */
    interface Listener {
        /** The first picture is there. [quietly]: a message over the app would end up in the next ones. */
        fun onStarted(quietly: Boolean)

        fun onCount(count: Int)

        /** No more pictures are taken. The ones there are wait for his tap. */
        fun onEnough()

        /** There's no picture at all, because of [why], and there won't be. */
        fun onFailed(why: Shot)

        /** He never came back, so the pictures are gone. */
        fun onForgotten()
    }

    private var taking = false
    private var started = false
    private var startedAt = 0L
    private var failures = 0

    /** The picture being taken, by number, or null between two. */
    private var waitingFor: Int? = null
    private var rounds = 0
    private var finishing: ((Boolean) -> Unit)? = null

    private val takeNext = Runnable { takeOne() }
    private val forget = Runnable {
        cancel()
        listener.onForgotten()
    }

    fun start() {
        taking = true
        startedAt = SystemClock.uptimeMillis()
        takeOne()
    }

    private fun takeOne() {
        if (!taking) return
        val round = ++rounds
        val askedAt = SystemClock.uptimeMillis()
        waitingFor = round
        worker.execute {
            camera.take { shot ->
                if (shot is Shot.Taken) stack.add(shot.picture)
                main.post { after(round, shot, askedAt) }
            }
        }
        // Android always answers, but a run must never hang on it.
        main.postDelayed({ after(round, Shot.Failed, askedAt) }, NO_ANSWER_MS)
    }

    private fun after(round: Int, shot: Shot, askedAt: Long) {
        if (waitingFor != round) return
        waitingFor = null
        finishing?.let { return handOver(it) }
        if (!taking) return
        when (shot) {
            is Shot.Taken -> {
                failures = 0
                if (!started) {
                    started = true
                    listener.onStarted(quietly = camera.seesOverlays)
                }
                listener.onCount(stack.count)
            }
            Shot.NotNow -> Unit
            // Later on, it's one page of the app that can't be shown: the rest still can.
            else -> if (!started && (shot != Shot.Failed || ++failures == MOST_FAILURES)) {
                cancel()
                return listener.onFailed(shot)
            }
        }
        val now = SystemClock.uptimeMillis()
        if (stack.isFull || now - startedAt >= LONGEST_MS) {
            taking = false
            main.postDelayed(forget, FORGOTTEN_MS)
            listener.onEnough()
        } else {
            main.postDelayed(takeNext, maxOf(0L, askedAt + EVERY_MS - now))
        }
    }

    /** His second tap. [then] gets whether there are any pictures. */
    fun finish(then: (Boolean) -> Unit) {
        if (finishing != null) return
        stop()
        // The one being taken belongs to the set too.
        if (waitingFor != null) finishing = then else handOver(then)
    }

    private fun handOver(then: (Boolean) -> Unit) = worker.execute {
        val any = stack.finish()
        main.post { then(any) }
    }

    fun cancel() {
        stop()
        waitingFor = null
        worker.execute(stack::cancel)
    }

    private fun stop() {
        taking = false
        main.removeCallbacks(takeNext)
        main.removeCallbacks(forget)
    }

    internal companion object {
        /** Android allows a picture every third of a second. */
        const val EVERY_MS = 400L
        const val LONGEST_MS = 3 * 60 * 1000L
        const val FORGOTTEN_MS = 10 * 60 * 1000L
        const val NO_ANSWER_MS = 3_000L
        const val MOST_FAILURES = 4
    }
}
