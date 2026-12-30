package app.parlance.feature.aboutyou

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.security.AesGcmKeyWrapper
import java.nio.file.Files
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** About you on the Fold8's screens. TEST DATA: an invented man, and an in-memory key for Android Keystore. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AboutYouScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val folder = Files.createTempDirectory("about-you-screen-test").toFile()
    private var key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val store = AboutYouStore({ folder }, AesGcmKeyWrapper(ABOUT_YOU_PURPOSE, { key }, { key }))
    private var clipboard: String? = null
    private var asked = 0

    private val answer = """
        Basics
        - TEST grew up by the sea
        - Two cats

        How I talk
        - Says "no doubt" a lot
    """.trimIndent()

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun settle(done: () -> Boolean) {
        composeRule.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            done()
        }
        composeRule.waitForIdle()
    }

    private fun show(): AboutYouViewModel {
        val model = AboutYouViewModel(store)
        composeRule.setContent {
            ParlanceTheme {
                AboutYouContent(
                    viewModel = model,
                    onBack = {},
                    onAsk = {
                        asked++
                        clipboard = QUESTION
                        true
                    },
                    onCopyQuestion = { clipboard = QUESTION },
                    clipboard = { clipboard },
                )
            }
        }
        settle { model.notes != null || model.unreadable }
        return model
    }

    /** MainActivity's manifest entry handles fold/unfold changes itself, so the test host must too. */
    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private fun tap(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo().performClick()

    private fun saved(): List<String> = runBlocking { store.load().notes.map { it.text } }

    private fun bringsItOverAndTidiesIt() {
        val model = show()
        composeRule.onNodeWithText("Nothing yet. Bring it over from ChatGPT, or type something yourself.").performScrollTo().assertIsDisplayed()

        tap(AboutYouTags.ASK)
        assertEquals(1, asked)
        // Back without copying anything: the question is still on the clipboard.
        tap(AboutYouTags.PASTE)
        composeRule.onNodeWithTag(AboutYouTags.NOTICE).performScrollTo().assertTextContains("That's still the question", substring = true)

        clipboard = answer
        tap(AboutYouTags.PASTE)
        settle { model.notes!!.notes.size == 3 }
        composeRule.onNodeWithTag(AboutYouTags.NOTICE).performScrollTo().assertTextContains("3 notes came over", substring = true)
        composeRule.onNodeWithText("How I talk").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Says \"no doubt\" a lot").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Remove: Two cats").performScrollTo().performClick()
        settle { model.notes!!.notes.size == 2 }
        assertFalse("Two cats" in saved())
        tap(AboutYouTags.UNDO)
        settle { model.notes!!.notes.size == 3 }

        tap(AboutYouTags.note(1))
        composeRule.onNodeWithTag(AboutYouTags.EDITED).performScrollTo().performTextReplacement("Three cats")
        tap(AboutYouTags.SAVE)
        settle { "Three cats" in saved() }

        composeRule.onNodeWithTag(AboutYouTags.TYPED).performScrollTo().performTextInput("TEST Makes chili")
        tap(AboutYouTags.ADD)
        settle { model.notes!!.notes.size == 4 }
        composeRule.onNodeWithText("More about you").performScrollTo().assertIsDisplayed()

        // A newer answer takes the place of the last one, never of his own words.
        clipboard = "- Swims now"
        tap(AboutYouTags.PASTE)
        settle { model.notes!!.notes.any { it.text == "Swims now" } }
        assertEquals(listOf("TEST Makes chili", "Three cats", "Swims now"), saved())

        composeRule.onNodeWithTag(AboutYouTags.USE).performScrollTo().assertIsOn().performClick()
        settle { !model.notes!!.inUse }
        composeRule.onNodeWithTag(AboutYouTags.USE).assertIsOff()
        assertTrue(runBlocking { store.notes() }.isEmpty())
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun coverScreen() = bringsItOverAndTidiesIt()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun coverScreenSideways() = bringsItOverAndTidiesIt()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerScreen() = bringsItOverAndTidiesIt()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun unfoldingKeepsWhatHeIsTypingAndDeletingAsksFirst() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        runBlocking { store.update { it.withAnswer(notesFrom(answer)) } }
        val model = show()
        composeRule.onNodeWithTag(AboutYouTags.TYPED).performScrollTo().performTextInput("TEST Half a tho")
        RuntimeEnvironment.setQualifiers("w739dp-h979dp")
        composeRule.waitForIdle()
        assertEquals("TEST Half a tho", model.typed)

        tap(AboutYouTags.DELETE)
        composeRule.onNodeWithText("Delete everything about you?").assertIsDisplayed()
        assertEquals("Nothing goes before he says so", 3, saved().size)
        composeRule.onNodeWithTag(AboutYouTags.CONFIRM_DELETE).performClick()
        settle { model.notes!!.notes.isEmpty() }
        assertTrue(folder.listFiles()!!.isEmpty())
        assertFalse("sea" in model.toString())
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun notesThatCantBeOpenedAreLeftAloneUntilHeDeletesThem() {
        runBlocking { store.update { it.withTyped("TEST Mine") } }
        key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val model = show()
        composeRule.onNodeWithTag(AboutYouTags.UNREADABLE).assertIsDisplayed()
        composeRule.onAllNodesWithTag(AboutYouTags.PASTE).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        assertEquals(1, folder.listFiles()!!.size)

        composeRule.onNodeWithTag(AboutYouTags.DELETE).performClick()
        composeRule.onNodeWithTag(AboutYouTags.CONFIRM_DELETE).performClick()
        settle { !model.unreadable }
        composeRule.onNodeWithTag(AboutYouTags.PASTE).performScrollTo().assertIsDisplayed()
    }
}
