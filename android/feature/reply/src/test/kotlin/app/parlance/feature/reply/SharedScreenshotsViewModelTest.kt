package app.parlance.feature.reply

import android.net.Uri
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.ChatReadLimits
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.Speaker.THEM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Screenshots shared into Parlance from another app (issue #57) reach the reply screen as if they'd
 * been picked with Add screenshots, and nothing is sent until Read is tapped. The pictures and
 * Gemini are test fakes; every address and chat here is made-up test data.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SharedScreenshotsViewModelTest {

    private val reader = FakeChatReader(readOutcome = ChatReadOutcome.Read(listOf(ConversationMessage(THEM, "Free on Friday?"))))
    private val pictures = FakeScreenshotPreparer()
    private val inbox = SharedConversationInbox()
    private val captured = ConversationHandoff()

    @Before
    fun useATestMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreTheMainDispatcher() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = ReplyViewModel(
        FakeReplyRepository(),
        reader,
        ReplyHandoff(),
        inbox,
        captured,
        FakeKeyboardSetup(),
        pictures,
        FakeMyUsernames(),
        FakeChatAreaFrames(),
        EmptyTestVault(),
    )

    @Test
    fun sharedScreenshotsAreReadIntoMemoryAtOnceAndNothingIsSentUntilRead() {
        val shared = testPictures(3, prefix = "content://test.shared/")
        inbox.deliverScreenshots(shared)

        val viewModel = viewModel()

        assertEquals("Each is read at once, in the order shared", shared, pictures.prepared)
        assertEquals(3, viewModel.state.screenshots.size)
        assertFalse(viewModel.state.screenshotsRead)
        assertNull(viewModel.state.work)
        assertNull(viewModel.state.pickNote)
        assertTrue("Nothing goes to Gemini before Read", reader.readings.isEmpty())
        assertTrue("The addresses don't wait in the inbox", inbox.takeScreenshots().isEmpty())

        viewModel.onReadScreenshots()

        assertEquals(3, reader.readings.single().screenshots.size)
    }

    @Test
    fun moreThanTenKeepsTheFirstTenAndSaysHowManyWerentAdded() {
        inbox.deliverScreenshots(testPictures(12))

        val viewModel = viewModel()

        assertEquals(ChatReadLimits.MAX_SCREENSHOTS, viewModel.state.screenshots.size)
        assertEquals("The rest aren't even opened", testPictures(10), pictures.prepared)
        assertEquals(PickNote(unreadable = 0, overLimit = 2), viewModel.state.pickNote)
    }

    @Test
    fun aSharedFileThatIsntAPictureIsLeftOutWithANote() {
        inbox.deliverScreenshots(listOf(Uri.parse("content://test.shared/0"), Uri.parse("content://test.shared/broken-notes.txt")))

        val viewModel = viewModel()

        assertEquals(1, viewModel.state.screenshots.size)
        assertEquals(PickNote(unreadable = 1, overLimit = 0), viewModel.state.pickNote)
    }

    @Test
    fun sharedScreenshotsWinOverAReadingTheScreenNeverPickedUp() {
        captured.offer(CapturedConversation(listOf(CapturedMessage("An older chat", CapturedSender.THEM)), CaptureMethod.SCREEN_READING))
        inbox.deliverScreenshots(testPictures(1))

        val viewModel = viewModel()

        assertEquals(1, viewModel.state.screenshots.size)
        assertTrue(viewModel.state.messages.isEmpty())
        assertNull(viewModel.state.origin)
        assertFalse("The old reading is dropped, not kept for later", captured.hasPending())
    }

    @Test
    fun theReplyScreenOpenedAgainLaterGetsNoScreenshots() {
        inbox.deliverScreenshots(testPictures(2))
        viewModel()

        val later = viewModel()

        assertTrue(later.state.screenshots.isEmpty())
        assertEquals(2, pictures.prepared.size)
    }
}
