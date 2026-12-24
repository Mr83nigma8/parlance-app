package app.parlance

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import app.parlance.feature.recording.RecordingTags
import app.parlance.feature.reply.ReplyScreenTags
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** TEST DATA. A fresh ACTION_SEND opens a second MainActivity while the original screen
 * remains on the stopped activity's stack. Exercise both sides of each handoff.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], shadows = [JourneyVideo::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareJourneyTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test @Config(qualifiers = "w475dp-h751dp") fun cover() = matrix()
    @Test @Config(qualifiers = "w751dp-h475dp") fun sideways() = matrix()
    @Test @Config(qualifiers = "w739dp-h979dp") fun inner() = matrix()

    private fun matrix() {
        for (screen in listOf("Dashboard", "Backup", "Help", "Chat check", "Keyboard rules")) {
            ActivityScenario.launch(MainActivity::class.java).use { original ->
                ui.onNodeWithText(screen).performScrollTo().performClick()
                ui.onNodeWithText("Get reply ideas").assertDoesNotExist()
                for (type in listOf("text/plain", "image/png", "video/mp4")) {
                    ui.onAllNodesWithText(screen)[0].assertExists()
                    original.moveToState(Lifecycle.State.CREATED)
                    share(type)
                    original.moveToState(Lifecycle.State.RESUMED)
                    ui.onAllNodesWithText(screen)[0].assertExists()
                    ui.onNodeWithText("Get reply ideas").assertDoesNotExist()
                    ui.onNodeWithText(TEST_MESSAGE, substring = true).assertDoesNotExist()
                    ui.onNodeWithTag(RecordingTags.FRAMES).assertDoesNotExist()
                    ui.onNodeWithTag(ReplyScreenTags.screenshot(0)).assertDoesNotExist()
                }
                original.onActivity { it.checkJourneyPrivacy() }
            }
        }
    }

    private fun share(type: String) {
        val app = RuntimeEnvironment.getApplication()
        val send = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType(type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val video = Uri.parse("content://test.example/" + TEST_MEDIA + ".mp4")
        when (type) {
            "text/plain" -> send.putExtra(Intent.EXTRA_TEXT, "Them: " + TEST_MESSAGE)
            "image/png" -> {
                val screenshot = Uri.parse("content://test.example/" + TEST_MEDIA + ".png")
                val bitmap = testFrame(360, 640)
                val bytes = ByteArrayOutputStream()
                try {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
                } finally {
                    bitmap.recycle()
                }
                shadowOf(app.contentResolver).registerInputStream(screenshot, ByteArrayInputStream(bytes.toByteArray()))
                send.putExtra(Intent.EXTRA_STREAM, screenshot)
            }
            "video/mp4" -> {
                JourneyVideo.opened = null
                send.putExtra(Intent.EXTRA_STREAM, video)
            }
        }

        ActivityScenario.launch<MainActivity>(send).use { shared ->
            when (type) {
                "text/plain" -> ui.onNodeWithTag(ReplyScreenTags.message(0))
                    .assertTextContains(TEST_MESSAGE, substring = true)
                "image/png" -> {
                    awaitTag(ReplyScreenTags.screenshot(0))
                    ui.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).assertTextContains("Read 1 screenshot")
                    ui.onNodeWithTag(ReplyScreenTags.message(0)).assertDoesNotExist()
                }
                "video/mp4" -> {
                    awaitTag(RecordingTags.FRAMES)
                    assertEquals(video, JourneyVideo.opened)
                    ui.onNodeWithTag(ReplyScreenTags.CONVERSATION).assertDoesNotExist()
                }
            }
            shared.onActivity {
                assertNull(it.intent.data)
                assertNull(it.intent.clipData)
                assertNull(it.intent.extras)
                it.checkJourneyPrivacy()
            }
        }
    }

    private fun awaitTag(tag: String) {
        ui.waitUntil(timeoutMillis = 20_000) {
            shadowOf(Looper.getMainLooper()).idle()
            ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }
}

/** TEST ONLY video decoder stand-in. Feed stationary generated frames through the real
 * frame selector, thumbnail maker and review screen. No video or chat fixture on disk.
 */
@Implements(MediaMetadataRetriever::class)
@Suppress("UNUSED_PARAMETER", "FunctionName")
class JourneyVideo {
    companion object {
        @Volatile var opened: Uri? = null

        @JvmStatic @Implementation fun __staticInitializer__() = Unit
    }

    @Implementation fun __constructor__() = Unit
    @Implementation fun setDataSource(context: Context, uri: Uri) {
        opened = uri
    }

    @Implementation fun extractMetadata(key: Int): String? = when (key) {
        MediaMetadataRetriever.METADATA_KEY_DURATION -> "1000"
        MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH -> "360"
        MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT -> "640"
        else -> null
    }

    @Implementation
    fun getScaledFrameAtTime(at: Long, option: Int, width: Int, height: Int): Bitmap = testFrame(width, height)

    @Implementation fun release() = Unit
}

private fun testFrame(width: Int, height: Int): Bitmap {
    val pixels = IntArray(width * height) { index ->
        val x = index % width
        val y = index / width
        if (x in 12..(width - 16) && y % 23 in 3..13 && x % 13 < 8) Color.BLACK else Color.WHITE
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
