package app.parlance.feature.assist

import android.accessibilityservice.AccessibilityService
import android.annotation.TargetApi
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.view.Display
import java.util.concurrent.Executor

/** An app's window: [id] is Android's number for it. [toString] leaves the app out. */
internal data class AppWindow(val id: Int, val app: String, val bounds: Box, val inFront: Boolean) {
    override fun toString(): String = "AppWindow($id)"
}

/**
 * Pictures through Android's accessibility screenshots, of the app that was in front when he tapped the
 * bubble, and of no other. On Android 14 and later each one shows only that app's window: not the
 * bubble, the clock or a notification. Where that doesn't work, such as for a page drawn on a surface of
 * its own, or on Android 11 to 13, it's a picture of the screen cut down to the app.
 */
@TargetApi(Build.VERSION_CODES.R)
internal class AccessibilityCamera(
    private val service: AssistAccessibilityService,
    private var window: AppWindow,
    private val windowContext: Context,
    private val worker: Executor,
) : ScreenCamera {

    @Volatile
    private var wholeScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    private var failures = 0

    override val seesOverlays: Boolean get() = wholeScreen

    override fun take(onShot: (Shot) -> Unit) {
        try {
            val now = service.windowNow(window) ?: return onShot(Shot.NotNow)
            window = now
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !wholeScreen) {
                service.takeScreenshotOfWindow(now.id, worker, Answer(onShot, ::checkWindow))
            } else if (now.inFront) {
                service.takeScreenshot(Display.DEFAULT_DISPLAY, worker, Answer(onShot) { cutToApp(it, now) })
            } else {
                // A menu or a notification is over the app, and would be in the picture.
                onShot(Shot.NotNow)
            }
        } catch (refused: SecurityException) {
            onShot(Shot.NotAllowed)
        } catch (failed: RuntimeException) {
            onShot(Shot.Failed)
        }
    }

    /** Parts Android left out, such as a page on a surface of its own, mean the whole screen is needed. */
    private fun checkWindow(picture: Bitmap): Shot {
        if (!hasHoles(picture)) return Shot.Taken(picture)
        picture.recycle()
        wholeScreen = true
        return Shot.NotNow
    }

    private fun cutToApp(picture: Bitmap, app: AppWindow): Shot {
        val area = app.bounds.intersect(ScreenAreas.safeArea(windowContext))?.intersect(Box(0, 0, picture.width, picture.height))
        if (area == null) {
            picture.recycle()
            return Shot.NotNow
        }
        val cut = Bitmap.createBitmap(picture, area.left, area.top, area.width, area.height)
        if (cut !== picture) picture.recycle()
        if (!hasHoles(cut)) return Shot.Taken(cut)
        cut.recycle()
        // Android paints an app that doesn't allow pictures black.
        return Shot.Protected
    }

    private inner class Answer(
        private val onShot: (Shot) -> Unit,
        private val use: (Bitmap) -> Shot,
    ) : AccessibilityService.TakeScreenshotCallback {

        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
            val shot = try {
                val picture = screenshot.hardwareBuffer.use { buffer ->
                    Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.let { wrapped ->
                        wrapped.copy(Bitmap.Config.ARGB_8888, false).also { wrapped.recycle() }
                    }
                }
                if (picture == null) Shot.Failed else use(picture)
            } catch (failed: RuntimeException) {
                Shot.Failed
            } catch (full: OutOfMemoryError) {
                Shot.Failed
            }
            onShot(shot)
        }

        override fun onFailure(errorCode: Int) = onShot(
            when (errorCode) {
                AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> Shot.NotAllowed
                AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> Shot.Protected
                AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT,
                AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW,
                -> Shot.NotNow
                else -> {
                    // If one window can't be pictured, the whole screen may still work.
                    if (++failures == 2) wholeScreen = true
                    Shot.Failed
                }
            },
        )
    }

    internal companion object {
        private const val GRID = 32

        /** Whether part of [picture] is missing (see-through), or all of it is plain black. */
        fun hasHoles(picture: Bitmap): Boolean {
            var missing = 0
            var black = 0
            for (row in 0 until GRID) {
                for (column in 0 until GRID) {
                    val pixel = picture.getPixel((2 * column + 1) * picture.width / (2 * GRID), (2 * row + 1) * picture.height / (2 * GRID))
                    if (Color.alpha(pixel) < 128) missing++ else if (pixel == Color.BLACK) black++
                }
            }
            val all = GRID * GRID
            return missing * 20 >= all || (missing + black) * 100 >= all * 99
        }
    }
}
