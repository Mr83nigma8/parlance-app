package app.parlance.feature.studio

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.designsystem.theme.ParlanceTheme
import android.graphics.Bitmap
import android.net.Uri
import app.parlance.core.studio.AdjustmentKind
import app.parlance.core.studio.AspectPreset
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
        val model = StudioViewModel(compose.activity.applicationContext)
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
        val model = StudioViewModel(compose.activity.applicationContext)
        model.showPhoto(photo())
        model.edit { change { update { it.rotatedClockwise() } } }
        model.open(Uri.EMPTY)
        // The pending render coalesces edits on Android’s main looper, outside the Compose clock.
        val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        val deadline = System.nanoTime() + 10_000_000_000L
        while (model.busy) {
            check(System.nanoTime() < deadline) { "Import did not finish" }
            main.idleFor(java.time.Duration.ofMillis(100))
            Thread.sleep(5)
        }
        assertEquals(R.string.studio_open_failed, model.notice)
        assertTrue(model.editor!!.dirty)
    }

    @Test
    fun missingPhotoPickerShowsErrorInsteadOfCrashing() {
        val model = StudioViewModel(compose.activity.applicationContext)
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
