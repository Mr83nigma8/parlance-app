package app.parlance.prototype.assist

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.text.TextUtils
import android.view.Display
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import java.util.Locale
import kotlin.math.roundToInt

/** Screen areas for the overlay windows, worked out again after every fold, unfold and rotation. */
object ScreenAreas {

    /**
     * A context for overlay windows on the main display. On Android 11+ it's a window context,
     * which follows the display when the Fold switches between its cover and inner screens.
     */
    fun overlayContext(context: Context): Context {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return app
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return app
        return app.createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }

    /** The whole display minus the status bar, the navigation bar and the camera cutout. */
    fun safeArea(windowContext: Context): Box {
        val windowManager = windowContext.getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return Box(
                bounds.left + insets.left,
                bounds.top + insets.top,
                bounds.right - insets.right,
                bounds.bottom - insets.bottom,
            )
        }
        // Android 10: no inset metrics for overlays, so keep clear of typical bar heights.
        val size = Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealSize(size)
        val density = windowContext.resources.displayMetrics.density
        return Box(0, (24 * density).roundToInt(), size.x, size.y - (48 * density).roundToInt())
    }

    /** The status bar and navigation bar heights, in pixels (zero where unknown). */
    fun systemBarHeights(windowContext: Context): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0 to 0
        val metrics = windowContext.getSystemService(WindowManager::class.java).currentWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        return bars.top to bars.bottom
    }
}

/** Activities draw edge to edge on recent Android versions; keep content clear of the bars and the cutout. */
object SystemBars {
    fun pad(view: View) {
        val left = view.paddingLeft
        val top = view.paddingTop
        val right = view.paddingRight
        val bottom = view.paddingBottom
        view.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    left + insets.systemWindowInsetLeft,
                    top + insets.systemWindowInsetTop,
                    right + insets.systemWindowInsetRight,
                    bottom + insets.systemWindowInsetBottom,
                )
            }
            insets
        }
    }
}

object Locales {
    /** True when the phone's language is written right to left, where your messages sit on the left. */
    fun isRtl(): Boolean = TextUtils.getLayoutDirectionFromLocale(Locale.getDefault()) == View.LAYOUT_DIRECTION_RTL
}
