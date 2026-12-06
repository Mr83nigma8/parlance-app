package app.parlance

import android.content.Intent
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import app.parlance.feature.reply.ReplyScreenTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Sharing text into Parlance from another app, on Android 17 (SDK 37) with Robolectric. */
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
    fun sharedTextOpensTheReplyScreenWithTheConversation() {
        val share = textShare("Them: Free on Friday?\nMe: Maybe!").setClass(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(share).use {
            composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Free on Friday?")
            composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Me")
        }
    }
}
