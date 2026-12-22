package app.parlance.feature.reply

import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.gateway.Speaker.ME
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
 * Who's who (issue #61): usernames in a chat read from a website become chips, That's me and That's
 * them label every message under one, the owner's username is saved and known the next time, and
 * Gemini's sorting drops the page's own text. Every chat, site and name here is invented test data,
 * made to look like what a dating site showed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WhoIsWhoViewModelTest {

    private val reader = FakeChatReader()
    private val captures = ConversationHandoff()
    private val usernames = FakeMyUsernames()
    private val frames = FakeChatAreaFrames()
    private val site = ChatSource("com.android.chrome", "nightowl-social.example")

    @Before
    fun useATestMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreTheMainDispatcher() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = ReplyViewModel(
        FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("Mostly the views, honestly!", null)))),
        reader,
        ReplyHandoff(),
        SharedConversationInbox(),
        captures,
        FakeKeyboardSetup(),
        FakeScreenshotPreparer(),
        usernames,
        frames,
        EmptyTestVault(),
    )

    private fun unknown(text: String) = CapturedMessage(text, CapturedSender.UNKNOWN)

    /** A chat read from a website that shows everyone on the same side, each message under a username. */
    private fun offerWebsiteChat(names: List<String> = listOf("MOONL1GHT", "NightOwl_88"), source: ChatSource? = site) {
        captures.offer(
            CapturedConversation(
                listOf(
                    unknown("MOONL1GHT"), unknown("Hey you, love the profile pic"),
                    unknown("NightOwl_88"), unknown("Thanks! Yours too"),
                    unknown("MOONL1GHT"), unknown("So what brings you here?"),
                ),
                CaptureMethod.SCREEN_READING,
                source,
                names,
            ),
        )
    }

    private val ReplyViewModel.texts get() = state.messages.map { it.text }
    private val ReplyViewModel.speakers get() = state.messages.map { it.speaker }

    @Test
    fun usernamesLeaveTheChatAndAreOfferedAsChips() {
        offerWebsiteChat()

        val viewModel = viewModel()

        assertEquals(listOf("Hey you, love the profile pic", "Thanks! Yours too", "So what brings you here?"), viewModel.texts)
        assertEquals(listOf("MOONL1GHT", "NightOwl_88", "MOONL1GHT"), viewModel.state.messages.map { it.author })
        assertEquals(listOf(null, null, null), viewModel.speakers)
        assertEquals(listOf(NameChip("MOONL1GHT", null), NameChip("NightOwl_88", null)), viewModel.state.names)
        assertTrue("Gemini can work out the rest", viewModel.state.needsSorting)
        assertTrue(viewModel.state.canAdjustChatArea)
        assertFalse(viewModel.state.toString().contains("MOONL1GHT"))
    }

    @Test
    fun thatsMeLabelsMyMessagesSavesMyUsernameAndTheOtherNameIsThem() {
        offerWebsiteChat()
        val viewModel = viewModel()

        viewModel.onMarkName(1, ME)

        assertEquals(listOf(THEM, ME, THEM), viewModel.speakers)
        assertEquals(listOf(NameChip("MOONL1GHT", THEM), NameChip("NightOwl_88", ME)), viewModel.state.names)
        assertFalse("Every sender is known now", viewModel.state.needsSorting)
        assertEquals(listOf(OwnUsername("nightowl-social.example", "NightOwl_88")), usernames.stored)
        assertEquals(UsernameNote.Saved("nightowl-social.example"), viewModel.state.usernameNote)
    }

    @Test
    fun thatsThemOnANameSavedByMistakeTakesItBack() {
        offerWebsiteChat()
        val viewModel = viewModel()
        viewModel.onMarkName(0, ME)

        viewModel.onMarkName(0, THEM)

        assertEquals(emptyList<OwnUsername>(), usernames.stored)
        assertNull(viewModel.state.usernameNote)
        assertEquals(listOf(THEM, ME, THEM), viewModel.speakers)
    }

    @Test
    fun nextTimeMyUsernameIsKnownWithoutATap() {
        usernames.stored = listOf(OwnUsername("nightowl-social.example", "NightOwl_88"))
        offerWebsiteChat()

        val viewModel = viewModel()

        assertEquals(listOf(THEM, ME, THEM), viewModel.speakers)
        assertEquals(listOf(NameChip("MOONL1GHT", THEM), NameChip("NightOwl_88", ME)), viewModel.state.names)
        assertEquals("Nothing more is saved", 0, usernames.saves)
    }

    @Test
    fun myUsernameIsFoundEvenWhenTheReadingDidNotSpotIt() {
        usernames.stored = listOf(OwnUsername("Another site", "NightOwl_88"))
        offerWebsiteChat(names = listOf("MOONL1GHT"))

        val viewModel = viewModel()

        assertEquals(listOf("Hey you, love the profile pic", "Thanks! Yours too", "So what brings you here?"), viewModel.texts)
        assertEquals(listOf(THEM, ME, THEM), viewModel.speakers)
    }

    @Test
    fun usernamesThatCantBeReadAreNeverWrittenOver() {
        usernames.stored = null
        offerWebsiteChat()
        val viewModel = viewModel()

        viewModel.onMarkName(1, ME)

        assertEquals("It's still labelled", listOf(THEM, ME, THEM), viewModel.speakers)
        assertNull(usernames.stored)
        assertEquals(0, usernames.saves)
        assertEquals(UsernameNote.NotSaved, viewModel.state.usernameNote)
    }

    @Test
    fun usernamesAreHiddenFromGeminiAndMineIsSentAsTheOwner() {
        usernames.stored = listOf(OwnUsername("Another site", "NightOwl_88"))
        offerWebsiteChat(names = listOf("MOONL1GHT"))
        val viewModel = viewModel()
        viewModel.onConversationChange("Still up for coffee?")

        viewModel.onSortSenders()

        val request = reader.sortRequests.single()
        assertTrue(request.names.toString(), "MOONL1GHT" in request.names)
        assertEquals(listOf("NightOwl_88"), request.ownNames)
        assertTrue(request.lines.take(3).all { it.fromScreen })
        assertFalse("A typed line isn't from the screen", request.lines.last().fromScreen)
    }

    @Test
    fun workingOutSendersDropsThePagesOwnTextAndFindsUsernames() {
        captures.offer(
            CapturedConversation(
                listOf(unknown("VELVET7KISS"), unknown("hey there"), unknown("Members online: 214"), unknown("hi! how are you?")),
                CaptureMethod.SCREEN_READING,
                site,
            ),
        )
        reader.sortAnswer = { SenderSortOutcome.Sorted(listOf(null, THEM, null, ME), names = setOf(0)) }
        val viewModel = viewModel()

        viewModel.onSortSenders()

        assertEquals(listOf("hey there", "hi! how are you?"), viewModel.texts)
        assertEquals(listOf(THEM, ME), viewModel.speakers)
        assertEquals("The name stops where the owner's message starts", listOf("VELVET7KISS", null), viewModel.state.messages.map { it.author })
        assertEquals(listOf(NameChip("VELVET7KISS", null)), viewModel.state.names)
    }

    @Test
    fun adjustChatAreaShowsTheFrameForTheAppTheChatCameFrom() {
        offerWebsiteChat()
        val viewModel = viewModel()

        assertTrue(viewModel.onAdjustChatArea())

        assertEquals(listOf(site), frames.asked)
        frames.shows = false
        assertFalse("Without Appear on top, the screen stays", viewModel.onAdjustChatArea())
    }

    @Test
    fun aChatWithoutASourceCantBeFramedAndClearForgetsTheNames() {
        offerWebsiteChat(source = null)
        val viewModel = viewModel()
        assertFalse(viewModel.state.canAdjustChatArea)
        assertFalse(viewModel.onAdjustChatArea())

        viewModel.onMarkName(1, ME)
        assertEquals("No platform to save it under", 0, usernames.saves)

        viewModel.onClear()
        assertEquals(emptyList<NameChip>(), viewModel.state.names)
        assertNull(viewModel.state.usernameNote)
    }

    @Test
    fun swappingMeAndThemSwapsTheNamesToo() {
        offerWebsiteChat()
        val viewModel = viewModel()
        viewModel.onMarkName(0, ME)

        viewModel.onSwapSpeakers()

        assertEquals(listOf(THEM, ME, THEM), viewModel.speakers)
        assertEquals(listOf(NameChip("MOONL1GHT", THEM), NameChip("NightOwl_88", ME)), viewModel.state.names)
    }
}
