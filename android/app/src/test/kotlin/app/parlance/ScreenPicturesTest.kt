package app.parlance

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws the real screens to build/screens, so a change of look can be seen before it's published, and
 * checks that they're black with the phone in light mode. Nobody's data is in them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenPicturesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun draw(name: String) {
        composeRule.waitForIdle()
        val view = composeRule.activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        composeRule.runOnUiThread { view.draw(Canvas(picture)) }
        val corner = picture.getPixel(4, picture.height / 2)
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use {
            picture.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        assertTrue("$name is black: ${Integer.toHexString(corner)}", listOf(16, 8, 0).all { (corner shr it) and 0xFF < 0x30 })
    }

    private fun open(label: String, name: String) {
        composeRule.onNodeWithText(label).performScrollTo().performClick()
        draw(name)
    }

    @Test
    fun home() = draw("home")

    @Test
    fun replies() = open("Get reply ideas", "replies")

    @Test
    fun photos() = open("Photos", "photos")

    @Test
    fun dates() = open("Date ideas", "dates")

    @Test
    fun setup() = open("Setup", "setup")

    @Test
    fun makeover() = open("Profile makeover", "makeover")

    @Test
    fun style() = open("Your style", "style")
}
