package app.parlance

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ActivityScenario
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.feature.assist.di.AssistDependencies
import dagger.hilt.android.EntryPointAccessors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowActivity

/**
 * Parlance's screens never become recent-apps pictures (issue #44), however MainActivity opens:
 * from the launcher, from a share, or from the bubble with a chat it read. Robolectric has no
 * recent-apps view, so [RecordingShadowActivity] records what MainActivity asks Android for.
 * Every message here is made-up test data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], shadows = [RecordingShadowActivity::class])
class RecentsPrivacyTest {

    private val context: Application = RuntimeEnvironment.getApplication()

    private val asked: List<Boolean>
        get() = RecordingShadowActivity.recentsPictures

    @Before
    fun forgetEarlierTests() {
        RecordingShadowActivity.recentsPictures.clear()
    }

    @Test
    fun theLauncherOpensParlanceWithoutRecentsPictures() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(launcher).use {
            assertEquals("Recent apps gets no picture of Parlance", listOf(false), asked)
        }
    }

    @Test
    fun aRecreatedActivityAsksAgain() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // Dark mode or a new language makes Android create the activity again.
            scenario.recreate()

            assertEquals("Each new activity asks for no picture", listOf(false, false), asked)
        }
    }

    @Test
    fun sharedTextOpensWithoutRecentsPictures() {
        val share = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "Free on Friday?")
            .setClass(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(share).use {
            assertEquals(listOf(false), asked)
        }
    }

    @Test
    fun sharedScreenshotsOpenWithoutRecentsPictures() {
        val share = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(Uri.parse("content://test.screenshots/1")))
            .setClass(context, MainActivity::class.java)

        ActivityScenario.launch<MainActivity>(share).use {
            assertEquals("The reply screen with shared screenshots gets no picture", listOf(false), asked)
        }
    }

    @Test
    fun theBubblesChatOpensWithoutRecentsPictures() {
        val dependencies = EntryPointAccessors.fromApplication(context, AssistDependencies::class.java)
        dependencies.conversationHandoff().offer(
            CapturedConversation(
                listOf(
                    CapturedMessage("Free on Friday?", CapturedSender.THEM),
                    CapturedMessage("Maybe! What did you have in mind?", CapturedSender.ME),
                ),
                CaptureMethod.SCREEN_READING,
            ),
        )
        val bubble = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_REPLY_TO_CAPTURE)

        ActivityScenario.launch<MainActivity>(bubble).use {
            assertFalse("The reply screen took the chat", dependencies.conversationHandoff().hasPending())
            assertEquals("The reply screen with the chat gets no picture", listOf(false), asked)
        }
    }
}

/**
 * TEST ONLY: Robolectric's own stand-in for Android's Activity, which also records each
 * `setRecentsScreenshotEnabled` call's value, oldest first. Each test's activities are new, so they
 * all get this stand-in. (A stand-in for Android's hidden `ActivityClient` doesn't work: earlier test
 * classes have already made its one shared instance.)
 */
@Implements(Activity::class)
class RecordingShadowActivity : ShadowActivity() {

    @Implementation(minSdk = Build.VERSION_CODES.TIRAMISU)
    fun setRecentsScreenshotEnabled(enabled: Boolean) {
        recentsPictures += enabled
    }

    companion object {
        /** What each `setRecentsScreenshotEnabled` call asked for: `false` means no picture. */
        val recentsPictures = mutableListOf<Boolean>()
    }
}
