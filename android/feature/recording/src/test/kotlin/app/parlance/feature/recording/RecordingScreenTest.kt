package app.parlance.feature.recording

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.ProfileDetail
import app.parlance.core.gateway.ProfileDetailKind
import app.parlance.core.gateway.ProfileReadOutcome
import app.parlance.core.gateway.Speaker
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The recording screen at the Galaxy Z Fold8's sizes, on Android 17 with Robolectric. TEST DATA throughout. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var world: RecordingTestWorld
    private lateinit var model: RecordingViewModel
    private var chatsReady = 0

    @Before
    fun setUp() {
        world = RecordingTestWorld()
    }

    @After
    fun tearDown() = world.close()

    private fun show(personId: String? = null) {
        world.found = FramesResult.Found(testFrames(8), leftOut = 2)
        model = world.viewModel()
        composeRule.setContent {
            ParlanceTheme {
                RecordingScreen(personId, onBack = {}, onChatReady = { chatsReady++ }, onOpenSettings = {}, viewModel = model)
            }
        }
    }

    private fun settle(what: String, condition: () -> Boolean) {
        waitUntil(what, condition)
        composeRule.waitForIdle()
    }

    private fun pick() {
        composeRule.runOnIdle { model.onPicked(TEST_VIDEO) }
        settle("frames") { model.step == RecordingStep.REVIEW }
    }

    private fun checkReview() {
        show()
        composeRule.onNodeWithTag(RecordingTags.CHOOSE).performScrollTo().assertIsDisplayed()
        pick()
        composeRule.onNodeWithText("8 of 8 pictures ticked").assertIsDisplayed()
        composeRule.onNodeWithTag(RecordingTags.READ_CHAT).assertIsEnabled()
        composeRule.onNodeWithTag(RecordingTags.FRAMES).performScrollToNode(hasTestTag(RecordingTags.frame(7)))
        composeRule.onNodeWithTag(RecordingTags.frame(7)).assertIsOn().performClick()
        composeRule.onNodeWithTag(RecordingTags.frame(7)).assertIsOff()
        composeRule.runOnIdle { assertEquals(7, model.ticked.size) }
    }

    /** From Your style: only his own messages are handed over, once each, and he can say the sides are swapped. */
    @Test
    @Config(qualifiers = COVER)
    fun aWholeConversationTeachesHisStyle() {
        world.found = FramesResult.Found(testFrames(3), leftOut = 0)
        world.chatAnswer = {
            ChatReadOutcome.Read(
                listOf(
                    ConversationMessage(Speaker.THEM, "TEST how was the climbing trip?"),
                    ConversationMessage(Speaker.ME, "TEST so good, my arms are gone"),
                    ConversationMessage(Speaker.THEM, "TEST worth it though"),
                    ConversationMessage(Speaker.ME, "TEST so good, my arms are gone"),
                ),
            )
        }
        model = world.viewModel()
        composeRule.setContent {
            ParlanceTheme {
                RecordingScreen(null, onBack = {}, onChatReady = { chatsReady++ }, onOpenSettings = {}, forStyle = true, viewModel = model)
            }
        }
        pick()
        assertEquals(FrameLimits.WHOLE_CONVERSATION, world.limits)
        composeRule.onNodeWithTag(RecordingTags.BUILD_PROFILE).assertDoesNotExist()
        composeRule.onNodeWithTag(RecordingTags.READ_CHAT).performClick()
        settle("the chat") { model.step == RecordingStep.CHAT_READY }

        composeRule.onNodeWithTag(RecordingTags.SWAP_SIDES).performScrollTo().performClick()
        composeRule.onNodeWithText("Yes, learn from my 2 messages").assertExists()
        composeRule.onNodeWithTag(RecordingTags.SWAP_SIDES).performScrollTo().performClick()
        composeRule.onNodeWithText("Yes, learn from my 1 message").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(1, chatsReady)
            assertEquals(listOf("TEST so good, my arms are gone"), world.style.take())
            assertEquals(emptyList<String>(), world.style.take())
            assertEquals(null, world.handoff.take())
            assertEquals(null, model.chat)
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreen() = checkReview()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverScreenSideways() = checkReview()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreen() = checkReview()

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsTheFramesAndTicks() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()
        pick()
        composeRule.runOnIdle { model.onTick(0) }
        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("7 of 8 pictures ticked").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun readingAChatHandsItOver() {
        world.chatAnswer = { ChatReadOutcome.Read(listOf(ConversationMessage(Speaker.THEM, "See you on the ferry"))) }
        show()
        pick()
        composeRule.onNodeWithTag(RecordingTags.READ_CHAT).performClick()
        settle("the chat") { model.handedOver }
        composeRule.runOnIdle { assertEquals("It opens once", 1, chatsReady) }
        assertEquals("See you on the ferry", world.handoff.take()!!.messages.single().text)
    }

    private fun aProfileFromTheBubble() {
        world.profileAnswer = {
            ProfileReadOutcome.Read(
                listOf(
                    ProfileDetail(ProfileDetailKind.USERNAME, "velvet.quokka", 0),
                    ProfileDetail(ProfileDetailKind.INTEREST, "TEST Salsa nights", 0),
                ),
            )
        }
        world.picturesFromTheBubble(4)
        show()
        settle("the pictures") { model.step == RecordingStep.REVIEW }
        composeRule.onNodeWithText("4 of 4 pictures ticked").assertIsDisplayed()
        composeRule.onNodeWithTag(RecordingTags.START_OVER).assertDoesNotExist()

        // Someone new, then the details.
        composeRule.onNodeWithTag(RecordingTags.BUILD_PROFILE).performScrollTo().performClick()
        settle("people") { model.step == RecordingStep.CHOOSE_PERSON }
        composeRule.onNodeWithTag(RecordingTags.SOMEONE_NEW).performScrollTo().performClick()
        settle("the name") { model.step == RecordingStep.NEW_PERSON }
        composeRule.onNodeWithTag(RecordingTags.NEW_NAME).performScrollTo().assertTextContains("velvet.quokka")
        composeRule.onNodeWithTag(RecordingTags.ADD_PERSON).performScrollTo().performClick()
        settle("details") { model.step == RecordingStep.DETAILS }
        composeRule.onNodeWithTag(RecordingTags.platform(0)).performScrollTo().assertTextContains("SDC")
        composeRule.runOnIdle { model.onBack() }

        // First messages, from the same reading.
        composeRule.onNodeWithTag(RecordingTags.FIRST_MESSAGES).assertIsEnabled().performScrollTo().performClick()
        settle("the profile") { model.handedOver }
        composeRule.runOnIdle { assertEquals("Reply ideas opens once", 1, chatsReady) }
        assertEquals("TEST Salsa nights", world.profiles.take()!!.lines.single().text)
        assertEquals("Read once", 1, world.profileReadings.size)
    }

    @Test
    @Config(qualifiers = COVER)
    fun aProfileFromTheBubbleOnTheCover() = aProfileFromTheBubble()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun aProfileFromTheBubbleOnTheCoverSideways() = aProfileFromTheBubble()

    @Test
    @Config(qualifiers = INNER)
    fun aProfileFromTheBubbleOnTheInnerScreen() = aProfileFromTheBubble()

    @Test
    @Config(qualifiers = COVER)
    fun aDetailIsSavedFromItsCard() {
        val cleo = world.person("Cleo Marrowick")
        world.profileAnswer = { ProfileReadOutcome.Read(listOf(ProfileDetail(ProfileDetailKind.HOBBY, "Flying kites", 2))) }
        show(cleo.value)
        settle("the person") { model.person != null }
        pick()
        composeRule.onNodeWithTag(RecordingTags.READ_CHAT).assertDoesNotExist()
        composeRule.onNodeWithText("Suggest details for Cleo Marrowick").performClick()
        settle("details") { model.step == RecordingStep.DETAILS }
        composeRule.onNodeWithText("From picture 3").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(RecordingTags.saveDetail(0)).performScrollTo().performClick()
        settle("saved") { model.details[0].status == DetailStatus.SAVED }
        composeRule.onNodeWithText("Saved to Cleo Marrowick").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("Flying kites"), world.facts(cleo).map { it.text })
    }

    @Test
    @Config(qualifiers = COVER)
    fun withNothingTickedTheButtonsWait() {
        show()
        pick()
        composeRule.runOnIdle { repeat(8) { model.onTick(it) } }
        composeRule.onNodeWithTag(RecordingTags.READ_CHAT).assertIsNotEnabled()
        composeRule.onNodeWithTag(RecordingTags.SAVE_TO_GALLERY).assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = COVER)
    fun etaShowsOnCover() = checkEtaShown()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun etaShowsOnSidewaysCover() = checkEtaShown()

    @Test
    @Config(qualifiers = INNER)
    fun etaShowsOnInner() = checkEtaShown()

    private fun checkEtaShown() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        world.findingGate = gate
        world.findingSecondsLeft = 42L
        show()
        composeRule.runOnIdle { model.onPicked(TEST_VIDEO) }
        settle("finding") { model.step == RecordingStep.FINDING_FRAMES && model.findingSecondsLeft == 42L }
        composeRule.onNodeWithText("About 42 seconds left.", substring = true).performScrollTo().assertIsDisplayed()
        gate.complete(Unit)
        settle("review") { model.step == RecordingStep.REVIEW }
    }

    /** MainActivity's manifest entry handles these changes itself, so the test's activity must too. */
    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private companion object {
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
    }
}
