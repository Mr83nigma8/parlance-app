package app.parlance.feature.assist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Checks the P bubble's Obsidian & Gold fill and Champagne outline (issue #115) on Android 17
 * (Robolectric native graphics) at the Galaxy Z Fold8's cover and inner screen sizes, upright and
 * sideways. Rendering over real third-party apps on the phone is Awaiting physical-device
 * verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BubbleAppearanceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = COVER_PORTRAIT)
    fun coverPortraitDrawsAnOutlinedOvalVisibleOverLightAndDarkApps() {
        checkRenderedBubbleOnCurrentScreen()
    }

    @Test
    @Config(qualifiers = COVER_LANDSCAPE)
    fun coverLandscapeDrawsAnOutlinedOvalVisibleOverLightAndDarkApps() {
        checkRenderedBubbleOnCurrentScreen()
    }

    @Test
    @Config(qualifiers = INNER_PORTRAIT)
    fun innerPortraitDrawsAnOutlinedOvalVisibleOverLightAndDarkApps() {
        checkRenderedBubbleOnCurrentScreen()
    }

    @Test
    @Config(qualifiers = INNER_LANDSCAPE)
    fun innerLandscapeDrawsAnOutlinedOvalVisibleOverLightAndDarkApps() {
        checkRenderedBubbleOnCurrentScreen()
    }

    @Test
    @Config(qualifiers = COVER_PORTRAIT)
    fun idleBubbleStaysAtLeastThreeToOneOverEveryGrayscaleAndBrandBackground() {
        val style = BubbleController.bubbleStyle(context)
        assertTrue(
            "Outline must stand out clearly from the obsidian fill",
            contrast(style.outlineColor, style.fillColor) >= 3.0,
        )

        // Check every neutral shade from pure black to pure white at idle opacity (90%).
        for (level in 0..255) {
            val bg = Color.rgb(level, level, level)
            val fillOverBg = composite(style.fillColor, bg, BubbleController.IDLE_ALPHA)
            val outlineOverBg = composite(style.outlineColor, bg, BubbleController.IDLE_ALPHA)
            val best = maxOf(contrast(fillOverBg, bg), contrast(outlineOverBg, bg))
            assertTrue(
                "Idle bubble over ${hexRgb(bg)} gave $best, expected >= 3.0",
                best >= 3.0,
            )
            val letterOverBg = composite(style.letterColor, bg, BubbleController.IDLE_ALPHA)
            val letterContrast = contrast(letterOverBg, fillOverBg)
            assertTrue(
                "Idle P over ${hexRgb(bg)} gave $letterContrast, expected >= 4.5",
                letterContrast >= 4.5,
            )
        }
    }

    @Test
    @Config(qualifiers = INNER_PORTRAIT)
    fun busyBubbleStaysAtLeastThreeToOneOverLightAndDarkApps() {
        val style = BubbleController.bubbleStyle(context)
        val appBackgrounds = listOf(
            "pure black" to Color.BLACK,
            "obsidian" to OBSIDIAN,
            "charcoal" to CHARCOAL,
            "dark surface" to DARK_SURFACE,
            "ivory" to IVORY,
            "pure white" to Color.WHITE,
        )

        for ((name, bg) in appBackgrounds) {
            val fillOverBg = composite(style.fillColor, bg, BubbleController.BUSY_ALPHA)
            val outlineOverBg = composite(style.outlineColor, bg, BubbleController.BUSY_ALPHA)
            val best = maxOf(contrast(fillOverBg, bg), contrast(outlineOverBg, bg))
            assertTrue(
                "Busy bubble over $name gave $best, expected >= 3.0",
                best >= 3.0,
            )
            val letterOverBg = composite(style.letterColor, bg, BubbleController.BUSY_ALPHA)
            val letterContrast = contrast(letterOverBg, fillOverBg)
            assertTrue(
                "Busy P over $name gave $letterContrast, expected >= 3.0",
                letterContrast >= 3.0,
            )
        }
    }

    @Test
    @Config(qualifiers = COVER_PORTRAIT)
    fun whileItTakesPicturesItsGoldAndCountsThem() {
        val style = BubbleController.bubbleStyle(context)
        val view = BubbleController.createBubble(context)
        with(BubbleController) { view.showTaking(12) }

        assertEquals("12\nDone", view.text.toString())
        assertEquals(style.outlineColor, (view.background as GradientDrawable).color?.defaultColor)
        assertTrue(contrast(view.currentTextColor, style.outlineColor) >= 4.5)
        assertTrue(view.contentDescription.toString().contains("12 so far"))

        // Both lines fit inside the circle, whatever the phone's text size.
        val size = (BubbleController.BUBBLE_DP * context.resources.displayMetrics.density).roundToInt()
        val exactly = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        view.measure(exactly, exactly)
        view.layout(0, 0, size, size)
        assertEquals(2, view.lineCount)
        assertTrue("${view.layout.height} of $size", view.layout.height <= size * 0.8)
        val widest = (0 until 2).maxOf { view.layout.getLineWidth(it) }
        assertTrue("$widest of $size", widest <= size * 0.8)
    }

    private fun checkRenderedBubbleOnCurrentScreen() {
        val density = context.resources.displayMetrics.density
        val expectedSize = (BubbleController.BUBBLE_DP * density).roundToInt()
        val expectedStroke = maxOf(1, (BubbleController.OUTLINE_DP * density).roundToInt())

        val style = BubbleController.bubbleStyle(context)
        assertEquals(context.getColor(R.color.assist_bubble), style.fillColor)
        assertEquals(context.getColor(R.color.assist_bubble_outline), style.outlineColor)
        assertEquals(expectedStroke, style.outlineWidthPx)
        assertEquals(context.getColor(R.color.assist_bubble_outline), style.letterColor)

        val view = BubbleController.createBubble(context)
        assertEquals(context.getString(R.string.assist_bubble_letter), view.text.toString())
        assertEquals(style.letterColor, view.currentTextColor)
        assertEquals(BubbleController.IDLE_ALPHA, view.alpha, 0.001f)

        val drawable = view.background as GradientDrawable
        assertEquals(GradientDrawable.OVAL, drawable.shape)
        assertEquals(style.fillColor, drawable.color?.defaultColor)

        view.measure(
            View.MeasureSpec.makeMeasureSpec(expectedSize, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(expectedSize, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, expectedSize, expectedSize)

        val bitmap = Bitmap.createBitmap(expectedSize, expectedSize, Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, expectedSize, expectedSize)
            drawable.draw(Canvas(bitmap))

            val mid = expectedSize / 2
            val ringOffset = expectedStroke / 2
            val perimeterPixels = listOf(
                bitmap.getPixel(ringOffset, mid),
                bitmap.getPixel(expectedSize - 1 - ringOffset, mid),
                bitmap.getPixel(mid, ringOffset),
                bitmap.getPixel(mid, expectedSize - 1 - ringOffset),
            )
            for (pixel in perimeterPixels) {
                assertColorClose("Perimeter ring must render the Champagne outline", style.outlineColor, pixel)
            }
            val centerPixel = bitmap.getPixel(mid, mid)
            assertColorClose("Center must render the Deep Bronze fill", style.fillColor, centerPixel)
            assertEquals("Corners outside the oval stay transparent", 0, Color.alpha(bitmap.getPixel(0, 0)))

            // Verify the actual rendered ring and fill pixels achieve >= 3:1 over dark and light apps.
            for (bg in listOf(Color.BLACK, OBSIDIAN, CHARCOAL, IVORY, Color.WHITE)) {
                val ringOverBg = composite(perimeterPixels.first(), bg, view.alpha)
                val fillOverBg = composite(centerPixel, bg, view.alpha)
                val best = maxOf(contrast(ringOverBg, bg), contrast(fillOverBg, bg))
                assertTrue(
                    "Rendered bubble over ${hexRgb(bg)} gave $best, expected >= 3.0",
                    best >= 3.0,
                )
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun assertColorClose(message: String, expected: Int, actual: Int) {
        assertEquals("$message (alpha)", Color.alpha(expected), Color.alpha(actual))
        val maxDiff = maxOf(
            abs(Color.red(expected) - Color.red(actual)),
            abs(Color.green(expected) - Color.green(actual)),
            abs(Color.blue(expected) - Color.blue(actual)),
        )
        assertTrue(
            "$message: expected ${hexArgb(expected)} but got ${hexArgb(actual)}",
            maxDiff <= 4,
        )
    }

    private fun hexRgb(color: Int): String = String.format(Locale.US, "#%06X", color and 0xFFFFFF)

    private fun hexArgb(color: Int): String = String.format(Locale.US, "#%08X", color)

    private fun composite(fg: Int, bg: Int, alpha: Float): Int {
        val inv = 1f - alpha
        val r = (Color.red(fg) * alpha + Color.red(bg) * inv).roundToInt().coerceIn(0, 255)
        val g = (Color.green(fg) * alpha + Color.green(bg) * inv).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(fg) * alpha + Color.blue(bg) * inv).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun contrast(first: Int, second: Int): Double {
        val a = luminance(first)
        val b = luminance(second)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun luminance(color: Int): Double =
        0.2126 * linear(Color.red(color)) +
            0.7152 * linear(Color.green(color)) +
            0.0722 * linear(Color.blue(color))

    private fun linear(channel: Int): Double {
        val s = channel / 255.0
        return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    private companion object {
        const val COVER_PORTRAIT = "w475dp-h751dp-420dpi"
        const val COVER_LANDSCAPE = "w751dp-h475dp-420dpi"
        const val INNER_PORTRAIT = "w739dp-h979dp-400dpi"
        const val INNER_LANDSCAPE = "w979dp-h739dp-400dpi"

        const val OBSIDIAN = 0xFF101010.toInt()
        const val CHARCOAL = 0xFF242424.toInt()
        const val DARK_SURFACE = 0xFF393834.toInt()
        const val IVORY = 0xFFFBF7EF.toInt()
    }
}
