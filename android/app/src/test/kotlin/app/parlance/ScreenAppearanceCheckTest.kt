package app.parlance

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Unit tests for [ScreenAppearanceCheck] using synthetic bitmaps (TEST DATA only). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenAppearanceCheckTest {

    private fun obsidianBitmap(width: Int = 400, height: Int = 600): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(0x0A, 0x0A, 0x0A))
        }

    @Test
    fun obsidianWithBrightGoldAndErrorContainerPasses() {
        val bitmap = obsidianBitmap()
        val canvas = Canvas(bitmap)
        val paint = Paint()
        // Neutral dark card (#1A1A1A)
        paint.color = Color.rgb(0x1A, 0x1A, 0x1A)
        canvas.drawRect(24f, 40f, 376f, 200f, paint)
        // Bright gold button (#D4AF37)
        paint.color = Color.rgb(0xD4, 0xAF, 0x37)
        canvas.drawRect(40f, 220f, 360f, 290f, paint)
        // Crimson error container (#5C0A14)
        paint.color = Color.rgb(0x5C, 0x0A, 0x14)
        canvas.drawRect(24f, 320f, 376f, 460f, paint)
        // Thin 2px gold border (#B08D2A)
        paint.color = Color.rgb(0xB0, 0x8D, 0x2A)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        canvas.drawRect(24f, 40f, 376f, 200f, paint)

        assertNull(ScreenAppearanceCheck.inspect(bitmap, density = 2f).failureMessage)
    }

    @Test
    fun lightModeBackgroundFails() {
        val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(0xF8, 0xF8, 0xF8))
        }
        assertNotNull(ScreenAppearanceCheck.inspect(bitmap, density = 2f).failureMessage)
    }

    @Test
    fun largeWarmDarkBrownCardFails() {
        val bitmap = obsidianBitmap()
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { color = Color.rgb(0x5A, 0x44, 0x14) }
        // 160x100 px (~80x50 dp) muddy brown card
        canvas.drawRect(40f, 120f, 200f, 220f, paint)

        assertNotNull(ScreenAppearanceCheck.inspect(bitmap, density = 2f).failureMessage)
    }

    @Test
    fun warmDarkBrownInsideExcludedPhotoRectPasses() {
        val bitmap = obsidianBitmap()
        val canvas = Canvas(bitmap)
        val photoRect = Rect(40, 120, 220, 300)
        val paint = Paint().apply { color = Color.rgb(0x5A, 0x44, 0x14) }
        canvas.drawRect(photoRect, paint)

        assertNotNull(ScreenAppearanceCheck.inspect(bitmap, density = 2f).failureMessage)
        assertNull(
            ScreenAppearanceCheck.inspect(bitmap, density = 2f, excludePhotos = listOf(photoRect)).failureMessage,
        )
    }
}
