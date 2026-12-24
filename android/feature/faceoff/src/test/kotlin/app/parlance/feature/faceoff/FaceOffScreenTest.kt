package app.parlance.feature.faceoff

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.designsystem.theme.ParlanceTheme
import android.graphics.Bitmap
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. No personal content or live services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class FaceOffScreenTest {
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
        val folder = Files.createTempDirectory("faceoff").toFile()
        try {
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val store = FaceOffStore({ folder }, AesGcmKeyWrapper("test", { key }, { key }))
            val sample = ByteArrayOutputStream().apply {
                Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, this)
            }.toByteArray()
            val round = Round(3, Purpose.MAIN, true)
            runBlocking { store.begin(round) { sample.copyOf() } }
            assertFalse(folder.walk().any { it.isFile && it.readBytes().contentEquals(sample) })
            val model = FaceOffViewModel(compose.activity.applicationContext, store)
            fun settle() {
                compose.waitForIdle()
                val end = System.nanoTime() + 10_000_000_000L
                while (model.busy) {
                    check(System.nanoTime() < end)
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    Thread.sleep(5)
                }
                compose.waitForIdle()
            }
            settle()
            var exits = 0
            compose.setContent { ParlanceTheme { FaceOffContent(model, { exits++ }) } }
            compose.onNodeWithText("Start comparing").performScrollTo().performClick()
            compose.onNodeWithTag(if (wide) "pair_wide" else "pair_cover").assertIsDisplayed()
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            assertEquals(0, exits)
            compose.onNodeWithContentDescription("Back").assertDoesNotExist()
            compose.onNodeWithText("Remove face-off").assertDoesNotExist()
            compose.onNodeWithText("Too close to call").performScrollTo().performClick()
            settle()
            compose.onNodeWithText("Undo last pick").performScrollTo().performClick()
            settle()
            repeat(3) {
                val photo = checkNotNull(model.result?.next).first
                compose.onNodeWithText("Photo " + photo).performScrollTo().performClick()
                settle()
            }
            compose.onNodeWithText("Return to ranking").performScrollTo().performClick()
            compose.onNodeWithText("Finish and keep ranking")
                .performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
            settle()
            compose.onNodeWithText("Saved rankings").performScrollTo().assertIsDisplayed()
            val final = runBlocking { store.load() }
            assertNull(final.active)
            assertEquals(3, final.rankings.single().order.size)
            assertEquals(1, folder.walk().count { it.isFile })
            val other = Round(3, Purpose.ACTIVITY, false)
            runBlocking {
                store.begin(other) { sample.copyOf() }
                store.closeRound(other, false)
            }
            assertEquals(1, folder.walk().count { it.isFile })
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun missingPhotoPickerShowsErrorInsteadOfCrashing() {
        val folder = Files.createTempDirectory("faceoff-missing-picker").toFile()
        try {
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val store = FaceOffStore({ folder }, AesGcmKeyWrapper("test", { key }, { key }))
            val model = FaceOffViewModel(compose.activity.applicationContext, store)
            val end = System.nanoTime() + 10_000_000_000L
            while (model.busy || model.archive == null) {
                check(System.nanoTime() < end) { "Timed out loading empty face-off store" }
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            compose.setContent {
                ParlanceTheme {
                    FaceOffContent(
                        model = model,
                        onBack = {},
                        launchPicker = { throw android.content.ActivityNotFoundException("TEST DATA no picker") },
                    )
                }
            }
            compose.onNodeWithText("Choose photos").performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(R.string.faceoff_error, model.error)
        } finally {
            folder.deleteRecursively()
        }
    }
}
