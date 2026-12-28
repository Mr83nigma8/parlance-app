package app.parlance.feature.assist

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.parlance.feature.assist.di.AssistDependencies
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.Executors

/**
 * The bubble as a screen recorder (owner request, 2026-12-27): he taps it, scrolls through a chat or a
 * profile, and taps it again. Parlance takes pictures of that app meanwhile, keeps the few that show
 * everything he scrolled past, and opens them on the same screen as a recording he adds himself, with
 * the same choices. The bubble is gold and counts them the whole time. Main thread only.
 */
object BubblePictures {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var run: PictureRun? = null

    /** True from his first tap until the pictures are handed over or gone. */
    val isRunning: Boolean get() = run != null

    /** Whether a tap takes pictures: he wants that, and screen reading is on. */
    internal fun canTake(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && BubblePrefs.takesPictures(context) && AssistAccessibilityService.current != null

    /** His first tap: finds the app in front, then starts. [insteadRead] reads the words on the screen where pictures don't work. */
    internal fun start(app: Context, insteadRead: () -> Unit) {
        val service = AssistAccessibilityService.current ?: return
        if (run != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        BubbleController.setBusy(true)
        worker.execute {
            val found = try {
                service.appInFront()
            } catch (gone: RuntimeException) {
                null
            }
            main.post {
                BubbleController.setBusy(false)
                when {
                    run != null || !BubbleController.isShowing -> Unit
                    found == null -> toast(app, R.string.assist_no_chat_on_screen)
                    else -> {
                        val (window, source) = found
                        val camera = AccessibilityCamera(service, window, ScreenAreas.overlayContext(app), worker)
                        begin(app, camera, dependencies(app).screenPictures().begin(source), insteadRead)
                    }
                }
            }
        }
    }

    /** Separate from [start], so tests can stand in for the camera. */
    internal fun begin(app: Context, camera: ScreenCamera, stack: PictureStack, insteadRead: () -> Unit) {
        val listener = object : PictureRun.Listener {
            override fun onStarted(quietly: Boolean) {
                if (!quietly) toast(app, R.string.assist_pictures_started)
            }

            override fun onCount(count: Int) = BubbleController.setTaking(count)

            override fun onEnough() = toast(app, R.string.assist_pictures_enough)

            override fun onFailed(why: Shot) {
                over()
                toast(
                    app,
                    when (why) {
                        Shot.Protected -> R.string.assist_pictures_protected
                        Shot.NotAllowed -> R.string.assist_pictures_not_allowed
                        else -> R.string.assist_pictures_failed
                    },
                )
                insteadRead()
            }

            override fun onForgotten() = over()
        }
        run = PictureRun(camera, stack, listener, worker).also { it.start() }
        BubbleController.setTaking(0)
    }

    /** His second tap: the pictures open. False when none are being taken. */
    internal fun finish(app: Context): Boolean {
        val current = run ?: return false
        BubbleController.setBusy(true)
        current.finish { any ->
            // Unless it was cancelled in the meantime.
            if (run === current) {
                over()
                if (any) dependencies(app).screenPictures().open(app) else toast(app, R.string.assist_pictures_none)
            }
        }
        return true
    }

    /** He held the bubble, turned it off, or turned screen reading off: the pictures are forgotten. False when there are none. */
    internal fun cancel(): Boolean {
        val current = run ?: return false
        current.cancel()
        over()
        return true
    }

    private fun over() {
        run = null
        BubbleController.setBusy(false)
    }

    private fun dependencies(app: Context): AssistDependencies =
        EntryPointAccessors.fromApplication(app.applicationContext, AssistDependencies::class.java)

    private fun toast(context: Context, message: Int) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
    }
}
