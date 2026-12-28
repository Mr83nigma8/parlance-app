package app.parlance

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.feature.assist.AssistAccessibilityService
import app.parlance.feature.assist.BubblePrefs
import app.parlance.feature.assist.ScreenshotConsentActivity
import app.parlance.feature.assist.di.AssistDependencies
import app.parlance.feature.recording.RecordingTags
import app.parlance.feature.reply.ReplyScreenTags
import dagger.hilt.android.EntryPointAccessors
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * Parlance Assist in the app (issue #47): the bubble's chat reaches the reply screen through the
 * in-memory hand-off, and the reader is declared in the app. Every message here is made-up test data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AssistFlowTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Application = RuntimeEnvironment.getApplication()
    private val dependencies: AssistDependencies
        get() = EntryPointAccessors.fromApplication(context, AssistDependencies::class.java)

    private val bubbleIntent: Intent
        get() = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_REPLY_TO_CAPTURE)

    private fun offerReading() {
        dependencies.conversationHandoff().offer(
            CapturedConversation(
                listOf(
                    CapturedMessage("Free on Friday?", CapturedSender.THEM),
                    CapturedMessage("Maybe! What did you have in mind?", CapturedSender.ME),
                ),
                CaptureMethod.SCREEN_READING,
            ),
        )
    }

    private fun startedActivities(): List<Intent> = generateSequence { shadowOf(context).nextStartedActivity }.toList()

    @Test
    fun theBubblesChatOpensTheReplyScreenOnce() {
        offerReading()

        ActivityScenario.launch<MainActivity>(bubbleIntent).use {
            composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Free on Friday?")
            composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Me")
            composeRule.onNodeWithTag(ReplyScreenTags.CAPTURE_NOTE).assertExists()
            assertFalse("The reply screen took the chat", dependencies.conversationHandoff().hasPending())
        }
    }

    @Test
    fun theBubbleOpensAFreshReplyScreenAndTheIntentCarriesNoChat() {
        startedActivities()

        dependencies.replyScreenLauncher().open(context)

        val opened = startedActivities().single()
        assertEquals(ComponentName(context, MainActivity::class.java), opened.component)
        assertEquals(MainActivity.ACTION_REPLY_TO_CAPTURE, opened.action)
        val fresh = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        assertEquals(fresh, opened.flags and fresh)
        assertNull(opened.extras)
        assertNull(opened.data)
    }

    private fun takePictures(count: Int) {
        val stack = dependencies.screenPictures().begin(ChatSource("com.android.chrome", site = "example.com"))
        repeat(count) { number ->
            // TEST DATA: stripes, different in every picture.
            val picture = Bitmap.createBitmap(270, 600, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture)
            val random = Random(number)
            for (y in 0 until 600 step 20) {
                canvas.drawRect(0f, y.toFloat(), 270f, y + 20f, Paint().apply { color = Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) })
            }
            stack.add(picture)
        }
        assertTrue(stack.finish())
    }

    /** The bubble's pictures open like a recording he adds himself (owner request, 2026-12-27). */
    @Test
    fun theBubblesPicturesOpenReadyToCheckAndTheIntentCarriesNone() {
        takePictures(3)
        startedActivities()

        dependencies.screenPictures().open(context)

        val opened = startedActivities().single()
        assertEquals(ComponentName(context, MainActivity::class.java), opened.component)
        assertEquals(MainActivity.ACTION_CHECK_PICTURES, opened.action)
        assertNull(opened.extras)
        assertNull(opened.data)
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_CHECK_PICTURES)).use {
            composeRule.waitForIdle()
            composeRule.onNodeWithText("3 of 3 pictures ticked").assertExists()
            composeRule.onNodeWithTag(RecordingTags.READ_CHAT).assertExists()
            composeRule.onNodeWithTag(RecordingTags.FIRST_MESSAGES).assertExists()
            composeRule.onNodeWithTag(RecordingTags.BUILD_PROFILE).assertExists()
            composeRule.onNodeWithTag(RecordingTags.SAVE_TO_GALLERY).assertExists()
        }
    }

    private fun openedBeside(): Boolean {
        startedActivities()
        dependencies.replyScreenLauncher().open(context)
        return startedActivities().single().flags and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT != 0
    }

    @Test
    @Config(qualifiers = "sw739dp-w739dp-h979dp")
    fun onTheOpenPhoneRepliesOpenBesideTheChatUntilHeTurnsThatOff() {
        assertTrue(openedBeside())
        ActivityScenario.launch<MainActivity>(bubbleIntent).use { scenario ->
            scenario.onActivity { it.onMultiWindowModeChanged(true, it.resources.configuration) }
            assertFalse("Already sharing the screen: asking again would cover the chat", openedBeside())
        }
        assertTrue("Parlance closed", openedBeside())

        BubblePrefs.setOpensBeside(context, false)
        assertFalse(openedBeside())
        BubblePrefs.setOpensBeside(context, true)
    }

    @Test
    @Config(qualifiers = "sw475dp-w475dp-h751dp")
    fun theCoverScreenHasRoomForOneApp() = assertFalse(openedBeside())

    @Test
    fun readingAScreenshotInsteadClosesParlanceThenAsksAndroid() {
        offerReading()

        ActivityScenario.launch<MainActivity>(bubbleIntent).use { scenario ->
            var activity: MainActivity? = null
            scenario.onActivity { activity = it }
            startedActivities()

            composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOT).performScrollTo().performClick()

            val consent = startedActivities().single { it.component?.className == ScreenshotConsentActivity::class.java.name }
            assertTrue("It opens in a task of its own", consent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertTrue("Parlance closes, so only the chat is in the picture", activity!!.isFinishing)
        }
    }

    @Test
    fun theAppDeclaresTheReaderAndGivesMlKitsMetricsNoWayOut() {
        val packageManager = context.packageManager
        val reader = packageManager.getServiceInfo(
            ComponentName(context, AssistAccessibilityService::class.java),
            PackageManager.GET_META_DATA,
        )
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", reader.permission)
        assertTrue(reader.metaData.getInt("android.accessibilityservice") != 0)
        // The bubble's pictures need this, and Android reads it from here.
        val abilities = context.resources.getXml(reader.metaData.getInt("android.accessibilityservice"))
        do { val event = abilities.next() } while (event != XmlPullParser.START_TAG)
        assertTrue(abilities.getAttributeBooleanValue("http://schemas.android.com/apk/res/android", "canTakeScreenshot", false))

        @Suppress("DEPRECATION")
        val services = packageManager.getPackageInfo(context.packageName, PackageManager.GET_SERVICES).services.orEmpty()
            .map { it.name }
        assertTrue("ML Kit's own parts are in the app: $services", services.any { it.startsWith("com.google.mlkit.") })
        assertFalse("ML Kit's metrics uploader must be removed: $services", TRANSPORT_DISCOVERY in services)
        assertThrows(PackageManager.NameNotFoundException::class.java) {
            packageManager.getServiceInfo(ComponentName(context.packageName, TRANSPORT_DISCOVERY), 0)
        }
    }

    private companion object {
        const val TRANSPORT_DISCOVERY = "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery"
    }
}
