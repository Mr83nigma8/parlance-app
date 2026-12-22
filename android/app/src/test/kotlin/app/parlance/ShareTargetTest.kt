package app.parlance

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.feature.recording.RecordingTags
import app.parlance.feature.reply.ReplyScreenTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Sharing text or screenshots into Parlance from another app, on Android 17 (SDK 37) with
 * Robolectric: which shares reach Parlance, and what it takes from them. ScreenshotShareTest opens
 * the reply screen with shared pictures. Every chat and address here is made-up test data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ShareTargetTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    private fun textShare(text: String?): Intent =
        Intent(Intent.ACTION_SEND).setType("text/plain").apply { if (text != null) putExtra(Intent.EXTRA_TEXT, text) }

    @Test
    @Suppress("DEPRECATION") // The int-flags query works on every SDK Robolectric runs.
    fun parlanceIsOfferedForSharedText() {
        val share = textShare("Them: Free on Friday?").setPackage(context.packageName)

        val targets = context.packageManager.queryIntentActivities(share, 0)

        assertEquals(listOf(MainActivity::class.java.name), targets.map { it.activityInfo.name })
    }

    @Test
    fun readsTheSharedText() {
        assertEquals("Them: Free on Friday?", ShareIntents.sharedText(textShare("Them: Free on Friday?")))
    }

    @Test
    fun ignoresEverythingElse() {
        assertNull(ShareIntents.sharedText(null))
        assertNull(ShareIntents.sharedText(Intent(Intent.ACTION_MAIN)))
        assertNull(ShareIntents.sharedText(textShare(null)))
        assertNull(ShareIntents.sharedText(textShare("   ")))
        assertNull(
            ShareIntents.sharedText(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_TEXT, "hi")),
        )
    }

    @Test
    fun sharedTextNeverReachesSavedState() {
        val share = textShare("Them: Pier tacos at noon?").setClass(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(share).use { scenario ->
            composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Pier tacos at noon?")

            val saved = Bundle()
            scenario.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(it, saved) }

            // Android copies the opening Intent's extras into saved state unless Parlance drops them.
            assertFalse("Nothing was saved, so this test checked nothing", saved.isEmpty)
            assertFalse("Saved state holds the shared chat", saved.mentions("Pier tacos"))
            scenario.onActivity { assertNull("The activity keeps no copy of the share", it.intent.extras) }
        }
    }

    @Test
    fun sharedTextOpensTheReplyScreenWithTheConversation() {
        val share = textShare("Them: Free on Friday?\nMe: Maybe!").setClass(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(share).use {
            composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Free on Friday?")
            composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Me")
        }
    }

    private fun picture(name: String): Uri = Uri.parse("content://test.screenshots/$name")

    private fun pictureShare(picture: Uri, type: String = "image/png"): Intent =
        Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, picture)

    private fun picturesShare(pictures: List<Uri>, type: String = "image/*"): Intent =
        Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(pictures))

    @Suppress("DEPRECATION") // The int-flags query works on every SDK Robolectric runs.
    private fun targetsFor(share: Intent): List<String> =
        context.packageManager.queryIntentActivities(share.setPackage(context.packageName), 0).map { it.activityInfo.name }.distinct()

    @Test
    fun parlanceIsOfferedForOneScreenshotOrSeveral() {
        val parlance = listOf(MainActivity::class.java.name)

        assertEquals("Samsung's screenshot toolbar", parlance, targetsFor(pictureShare(picture("1"), type = "image/png")))
        assertEquals("A JPEG from Gallery", parlance, targetsFor(pictureShare(picture("1"), type = "image/jpeg")))
        assertEquals("Several from Gallery", parlance, targetsFor(picturesShare(listOf(picture("1"), picture("2")))))
        assertEquals("Pictures mixed with other files", parlance, targetsFor(picturesShare(listOf(picture("1")), type = "*/*")))
    }

    @Test
    fun parlanceIsntOfferedForOtherTypes() {
        assertEquals("Several videos", emptyList<String>(), targetsFor(picturesShare(listOf(picture("1")), type = "video/mp4")))
        for (type in listOf("application/pdf", "audio/mpeg")) {
            assertEquals(type, emptyList<String>(), targetsFor(pictureShare(picture("1"), type = type)))
            assertEquals(type, emptyList<String>(), targetsFor(picturesShare(listOf(picture("1")), type = type)))
        }
        assertEquals("Several texts", emptyList<String>(), targetsFor(picturesShare(listOf(picture("1")), type = "text/plain")))
    }

    @Test
    fun readsOneSharedScreenshot() {
        assertEquals(listOf(picture("1")), ShareIntents.sharedPictures(pictureShare(picture("1"))))
    }

    @Test
    fun readsAnAndroidScreenshotShareOnceThoughItNamesThePictureThreeTimes() {
        // As Android's own screenshot tool shares: the address as the data, the stream and the clip.
        val share = pictureShare(picture("1")).setDataAndType(picture("1"), "image/png")
            .apply { clipData = ClipData(ClipDescription("content", arrayOf("image/png")), ClipData.Item(picture("1"))) }

        assertEquals(listOf(picture("1")), ShareIntents.sharedPictures(share))
    }

    @Test
    fun readsSeveralInTheOrderSharedEachOnce() {
        val shared = (1..12).map { picture("$it") }

        assertEquals(shared, ShareIntents.sharedPictures(picturesShare(shared + picture("3"))))
    }

    @Test
    fun readsPicturesFromTheClipWhenAnAppPutsThemOnlyThere() {
        val share = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*").apply {
            clipData = ClipData.newRawUri(null, picture("1")).apply { addItem(ClipData.Item(picture("2"))) }
        }

        assertEquals(listOf(picture("1"), picture("2")), ShareIntents.sharedPictures(share))
    }

    @Test
    fun aMixOfTextAndPicturesGivesThePicturesAndLeavesTheTextOut() {
        val withCaption = pictureShare(picture("1")).putExtra(Intent.EXTRA_TEXT, "Them: Free on Friday?")
        assertEquals(listOf(picture("1")), ShareIntents.sharedPictures(withCaption))
        assertNull("A caption or link isn't the chat", ShareIntents.sharedText(withCaption))

        val mixedFiles = picturesShare(listOf(picture("1"), Uri.parse("content://test.files/notes.txt")), type = "*/*")
            .putExtra(Intent.EXTRA_TEXT, "Them: Free on Friday?")
        assertEquals("Every file is offered; the reply screen opens only pictures", 2, ShareIntents.sharedPictures(mixedFiles).size)
        assertNull(ShareIntents.sharedText(mixedFiles))
    }

    @Test
    fun aTextShareStaysATextShare() {
        val share = textShare("Them: Free on Friday?").putExtra(Intent.EXTRA_STREAM, picture("1"))

        assertEquals("Them: Free on Friday?", ShareIntents.sharedText(share))
        assertTrue(ShareIntents.sharedPictures(share).isEmpty())
    }

    @Test
    fun takesNoPicturesFromAnythingElse() {
        val none = emptyList<Uri>()
        assertEquals(none, ShareIntents.sharedPictures(null))
        assertEquals(none, ShareIntents.sharedPictures(Intent(Intent.ACTION_MAIN)))
        assertEquals("Another type", none, ShareIntents.sharedPictures(pictureShare(picture("1"), type = "video/mp4")))
        assertEquals("No type", none, ShareIntents.sharedPictures(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, picture("1"))))
        assertEquals("No picture", none, ShareIntents.sharedPictures(Intent(Intent.ACTION_SEND).setType("image/png")))
        assertEquals(
            "Android shares files as content: addresses; a file: one could point at Parlance's own files",
            none,
            ShareIntents.sharedPictures(pictureShare(Uri.parse("file:///data/data/app.parlance/files/secret.png"))),
        )
    }

    @Test
    fun theActivitysCopyOfAShareHoldsNothingShared() {
        val share = pictureShare(picture("1")).setDataAndType(picture("1"), "image/png")
            .putExtra(Intent.EXTRA_TEXT, "Them: Free on Friday?")
            .apply { clipData = ClipData.newRawUri(null, picture("1")) }

        val kept = ShareIntents.withoutSharedContent(share)

        assertNull(kept.extras)
        assertNull(kept.clipData)
        assertNull(kept.data)
        assertEquals(Intent.ACTION_SEND, kept.action)
        assertEquals("The share itself is left as it was", listOf(picture("1")), ShareIntents.sharedPictures(share))
    }

    @Test
    fun oddExtrasGiveOnlyRealAddresses() {
        val notAnAddress = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, "content://test.screenshots/1")
        assertEquals(emptyList<Uri>(), ShareIntents.sharedPictures(notAnAddress))

        val mixedList = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf<Parcelable>(picture("1"), Bundle(), picture("2")))
        assertEquals(listOf(picture("1"), picture("2")), ShareIntents.sharedPictures(mixedList))
    }

    @Test
    fun parlanceIsOfferedForOneScreenRecording() {
        assertEquals(listOf(MainActivity::class.java.name), targetsFor(pictureShare(picture("1"), type = "video/mp4")))
    }

    @Test
    fun readsOneSharedVideosAddress() {
        assertEquals(picture("1"), ShareIntents.sharedVideo(pictureShare(picture("1"), type = "video/mp4")))
        assertNull("Pictures aren't videos", ShareIntents.sharedVideo(pictureShare(picture("1"))))
        assertNull(ShareIntents.sharedVideo(pictureShare(Uri.parse("file:///data/data/app.parlance/files/x.mp4"), type = "video/mp4")))
        assertNull(ShareIntents.sharedVideo(Intent(Intent.ACTION_SEND).setType("video/mp4")))
        assertNull(ShareIntents.sharedVideo(null))
    }

    @Test
    fun aSharedVideoOpensTheRecordingScreenAndItsAddressIsNeverSaved() {
        val share = pictureShare(Uri.parse("content://test.recordings/CANARY"), type = "video/mp4").setClass(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(share).use { scenario ->
            composeRule.onNodeWithTag(RecordingTags.BACK).assertExists()
            val saved = Bundle()
            scenario.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(it, saved) }
            assertFalse(saved.isEmpty)
            assertFalse("Saved state holds the video's address", saved.mentions("CANARY"))
        }
    }
}
