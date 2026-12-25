package app.parlance.feature.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.common.PhotoShelf
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.BackgroundCleaner
import app.parlance.core.gateway.BackgroundOutcome
import app.parlance.core.gateway.ChatImage
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.studio.AdjustmentKind
import app.parlance.core.studio.AspectPreset
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** TEST DATA only. No personal content or live services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class StudioScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun cover() = exercise(false)

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sideways() = exercise(true)

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun unfolded() = exercise(true)

    private fun exercise(wide: Boolean) {
        val model = StudioViewModel(compose.activity.applicationContext, FakeShelf())
        model.showPhoto(photo())
        var exits = 0
        compose.setContent { ParlanceTheme { StudioContent(model, { exits++ }) } }
        compose.onNodeWithTag(if (wide) "studio_wide" else "studio_cover").assertIsDisplayed()
        compose.onNodeWithText("Rotate 90°").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, model.editor!!.stack.rotationTurns)
        compose.onNodeWithText("Undo").performScrollTo().performClick()
        compose.waitForIdle()
        assertFalse(model.editor!!.dirty)
        compose.onNodeWithText("Redo").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Keep editing").performClick()
        assertEquals(0, exits)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.waitForIdle()
        assertEquals(1, exits)
    }

    private fun photo() = Source(Uri.parse("content://test/photo"), Bitmap.createBitmap(8, 4, Bitmap.Config.ARGB_8888))

    @Test
    fun dragIsOneStepAndNewSavePointSurvivesUndo() {
        val editor = Editor(photo())
        for (v in 1..10) editor.drag(editor.stack.copy(contrast = v / 10f))
        editor.commit()
        editor.markSaved()
        assertFalse(editor.dirty)
        editor.change { undo() }
        assertFalse(editor.canUndo)
        assertTrue(editor.stack.isIdentity)
        editor.change { redo() }
        assertEquals(1f, editor.stack.contrast, 0f)
        assertFalse(editor.dirty)
        editor.change { resetOne(AdjustmentKind.CONTRAST) }
        assertTrue(editor.stack.isIdentity)
    }

    @Test
    fun geometryAndAutoKeepTheOriginal() {
        val editor = Editor(photo())
        editor.change { update { it.rotatedClockwise() } }
        editor.crop(AspectPreset.SQUARE_1_1)
        editor.enhance()
        val result = editor.source.pixels.render(editor.stack)
        assertEquals(4, result.width)
        assertEquals(4, result.height)
        assertEquals(8, editor.source.original.width)
        assertFalse(editor.source.toString().contains("content:"))
    }

    @Test
    fun badInputKeepsPreviousEdits() {
        val model = StudioViewModel(compose.activity.applicationContext, FakeShelf())
        model.showPhoto(photo())
        model.edit { change { update { it.rotatedClockwise() } } }
        model.open(Uri.EMPTY)
        settle(model)
        assertEquals(R.string.studio_open_failed, model.notice)
        assertTrue(model.editor!!.dirty)
    }

    /** The pending render coalesces edits on Android’s main looper, outside the Compose clock. */
    private fun settle(model: StudioViewModel) {
        val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        val deadline = System.nanoTime() + 10_000_000_000L
        while (model.busy) {
            check(System.nanoTime() < deadline) { "Still busy" }
            main.idleFor(java.time.Duration.ofMillis(100))
            Thread.sleep(5)
        }
    }

    /** TEST FAKE of Photos' library, holding one generated picture. */
    private class FakeShelf(private val jpeg: ByteArray? = null) : PhotoShelf {
        val added = mutableListOf<Pair<ByteArray, String?>>()
        var hasRoom = true

        override suspend fun photo(id: String): ByteArray? = jpeg

        override suspend fun add(jpeg: ByteArray, editOf: String?): Boolean = hasRoom.also { if (it) added += jpeg to editOf }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aPhotoFromPhotosIsEditedAndFiledBesideIt() {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, out)
        val shelf = FakeShelf(out.toByteArray())
        val model = StudioViewModel(compose.activity.applicationContext, shelf)
        model.openFromPhotos("TEST-ID")
        settle(model)
        model.edit { change { update { it.rotatedClockwise() } } }
        // Unfolding shows the screen again, which mustn't open the photo over his edits.
        model.openFromPhotos("TEST-ID")
        settle(model)
        assertTrue(model.editor!!.dirty)

        shelf.hasRoom = false
        model.addToPhotos()
        settle(model)
        assertEquals(R.string.studio_add_failed, model.notice)
        assertTrue("Still unsaved", model.editor!!.dirty)

        shelf.hasRoom = true
        model.addToPhotos()
        settle(model)
        assertEquals(R.string.studio_added, model.notice)
        assertFalse(model.editor!!.dirty)
        val (picture, original) = shelf.added.single()
        assertEquals("TEST-ID", original)
        val turned = BitmapFactory.decodeByteArray(picture, 0, picture.size)
        assertEquals(20 to 40, turned.width to turned.height)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aCleanedBackgroundIsUnsavedAndHisPhotoComesBack() {
        fun jpeg(width: Int) = ByteArrayOutputStream().also {
            Bitmap.createBitmap(width, 20, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()
        val shelf = FakeShelf(jpeg(40))
        var answer: BackgroundOutcome = BackgroundOutcome.Failed(GeminiProblem.NoConnection)
        val model = StudioViewModel(compose.activity.applicationContext, shelf, BackgroundCleaner { answer })
        model.openFromPhotos("TEST-ID")
        settle(model)
        model.cleanBackground()
        settle(model)
        assertEquals(R.string.studio_clean_offline, model.notice)
        assertFalse(model.canPutBack)

        answer = BackgroundOutcome.Cleaned(ChatImage("image/jpeg", jpeg(30)))
        model.cleanBackground()
        settle(model)
        assertEquals(30, model.editor!!.source.original.width)
        assertTrue("Leaving asks first", model.editor!!.dirty)
        model.addToPhotos()
        settle(model)
        assertEquals("TEST-ID", shelf.added.single().second)
        model.putBack()
        assertEquals(40, model.editor!!.source.original.width)
    }

    @Test
    fun missingPhotoPickerShowsErrorInsteadOfCrashing() {
        val model = StudioViewModel(compose.activity.applicationContext, FakeShelf())
        compose.setContent {
            ParlanceTheme {
                StudioContent(
                    model = model,
                    onBack = {},
                    launchPicker = { throw android.content.ActivityNotFoundException("TEST DATA no picker") },
                )
            }
        }
        compose.onNodeWithText("Open photo").performClick()
        compose.waitForIdle()
        assertEquals(R.string.studio_open_failed, model.notice)
    }
}
