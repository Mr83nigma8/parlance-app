package app.parlance.feature.reply

import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A chat read from a screen recording (issue #118) reaches the reply screen. TEST DATA: invented chats. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class RecordedChatViewModelTest {

    private val handoff = ConversationHandoff()

    @Before
    fun useATestMainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun restoreTheMainDispatcher() = Dispatchers.resetMain()

    private fun viewModel() = ReplyViewModel(
        FakeReplyRepository(),
        FakeChatReader(),
        ReplyHandoff(),
        SharedConversationInbox(),
        handoff,
        FakeKeyboardSetup(),
        FakeScreenshotPreparer(),
        FakeMyUsernames(),
        FakeChatAreaFrames(),
        EmptyTestVault(),
    )

    private fun offer(method: CaptureMethod) = handoff.offer(
        CapturedConversation(
            listOf(CapturedMessage("See you on the ferry", CapturedSender.THEM), CapturedMessage("Bring a jacket", CapturedSender.UNKNOWN)),
            method,
        ),
    )

    @Test
    fun anOpenReplyScreenTakesItWhenItShowsAgain() {
        val viewModel = viewModel()
        viewModel.onConversationChange("Me: Typed before")

        offer(CaptureMethod.RECORDING)
        viewModel.onScreenResumed()

        assertEquals(listOf("See you on the ferry", "Bring a jacket", "Typed before"), viewModel.state.messages.map { it.text })
        assertEquals(listOf(Speaker.THEM, null, Speaker.ME), viewModel.state.messages.map { it.speaker })
        assertEquals(ChatOrigin.RECORDING, viewModel.state.origin)
        assertFalse(handoff.hasPending())
    }

    @Test
    fun aNewReplyScreenTakesItToo() {
        offer(CaptureMethod.RECORDING)
        assertEquals(2, viewModel().state.messages.size)
    }

    @Test
    fun anOpenReplyScreenLeavesTheBubblesChatAlone() {
        val viewModel = viewModel()
        offer(CaptureMethod.SCREEN_READING)
        viewModel.onScreenResumed()
        assertTrue(viewModel.state.messages.isEmpty())
        assertTrue(handoff.hasPending())
    }
}
