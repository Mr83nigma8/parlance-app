package app.parlance.feature.reply

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import app.parlance.core.gateway.ChatImage

/**
 * TEST FAKE, for tests only: "prepares" any picture as made-up bytes and a tiny blank thumbnail,
 * without reading a file. Pictures whose address contains "broken" can't be read, and
 * [bytesEach] sets how big each one is.
 */
class FakeScreenshotPreparer(var bytesEach: Int = 64) : ScreenshotPreparer {

    val prepared = mutableListOf<Uri>()

    override suspend fun prepare(uri: Uri): PreparedScreenshot? {
        if ("broken" in uri.toString()) return null
        prepared += uri
        val bytes = ByteArray(bytesEach) { it.toByte() }
        // Android's own bitmap, which Robolectric's default graphics can make, as the thumbnail.
        return PreparedScreenshot(listOf(ChatImage("image/jpeg", bytes)), Bitmap.createBitmap(9, 16, Bitmap.Config.ARGB_8888).asImageBitmap())
    }
}

/** TEST ONLY: addresses that stand in for pictures picked in Android's photo picker. */
fun testPictures(count: Int, prefix: String = "content://test.pictures/"): List<Uri> = List(count) { Uri.parse("$prefix$it") }
