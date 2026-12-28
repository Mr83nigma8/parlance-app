package app.parlance.feature.reply

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ProfileHandoff
import app.parlance.core.common.ProfileLine
import app.parlance.core.common.RecordedProfile
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ProfileDetail
import app.parlance.core.gateway.ProfileDetailKind
import app.parlance.core.gateway.ProfileReadOutcome
import app.parlance.core.gateway.ProfileReader
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.model.ListedApps
import app.parlance.core.vault.ConnectionVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** First messages from a screen recording of a profile (owner request, 2026-12-27). TEST DATA: everyone is invented. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class RecordedProfileTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val replies = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST Who taught you two to salsa?", null))))
    private val profiles = ProfileHandoff()
    private var read: ProfileReadOutcome = ProfileReadOutcome.NothingFound

    private fun viewModel(vault: ConnectionVault = EmptyTestVault()) = ReplyViewModel(
        replies, FakeChatReader(), ReplyHandoff(), SharedConversationInbox(), ConversationHandoff(), FakeKeyboardSetup(),
        FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), vault,
        profileReader = ProfileReader { read },
        profiles = profiles,
    )

    private fun offer(personId: String? = null) = profiles.offer(
        RecordedProfile(
            lines = listOf(ProfileLine("nickname", "TEST Robin"), ProfileLine("note", "TEST We love salsa nights. Say hi to velvet.quokka!")),
            personId = personId,
            username = "velvet.quokka",
            platform = "SDC",
        ),
    )

    private fun show(model: ReplyViewModel) = composeRule.setContent {
        ParlanceTheme { ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = model) }
    }

    private fun writesAtOnce() {
        offer()
        val model = viewModel()
        show(model)
        composeRule.waitForIdle()

        val sent = replies.requests.single()
        assertTrue(sent.isOpener && sent.fromProfile)
        assertEquals(listOf("nickname", "note"), sent.profileFacts.map { it.category })
        assertTrue("Their username is hidden from Gemini", "velvet.quokka" in sent.names)
        // He came for these, so they're in view without scrolling.
        composeRule.onNodeWithText("TEST Who taught you two to salsa?").assertIsDisplayed()
        composeRule.runOnIdle { assertFalse(model.state.jumpToIdeas) }
        composeRule.onNodeWithTag(ReplyScreenTags.SHOW_ALL).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.PROFILE).performScrollTo().assertIsDisplayed()
        assertNull("It's handed over once", profiles.take())
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun coverScreen() = writesAtOnce()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun coverScreenSideways() = writesAtOnce()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerScreen() = writesAtOnce()

    @Test
    fun addingThemStartsFromWhatTheProfileShows() {
        offer()
        val model = viewModel()
        model.onStartCreatePerson()

        val form = model.state.personPicker as PersonPickerStep.CreatePerson
        assertEquals("TEST Robin", form.name)
        assertEquals("velvet.quokka", form.handle)
        assertEquals(ListedApps.SDC, form.platform.resolved)
    }

    @Test
    fun fromSomeonesPageItsForThem() {
        ReplyTestVault().use { people ->
            val cici = people.seedCici()
            offer(cici.value)
            val model = viewModel(people.vault)
            show(model)
            composeRule.waitUntil(10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                replies.requests.isNotEmpty()
            }

            assertEquals(cici, model.state.selectedPerson?.id)
            val told = replies.requests.single().profileFacts.map { it.text }
            assertTrue("What he confirmed about her goes along", ReplyTestPeople.CICI_HOBBY in told)
            assertFalse(ReplyTestPeople.CICI_UNCONFIRMED_SECRET in told)
        }
    }

    @Test
    fun besideAChatItWaitsForHisTap() {
        val model = viewModel()
        model.onConversationChange("Them: TEST Hey you")
        offer()

        model.onScreenResumed()

        assertTrue(replies.requests.isEmpty())
        assertEquals(2, model.state.profile.size)
        model.onGetReplies()
        assertFalse(replies.requests.single().isOpener)
        assertEquals("TEST Hey you", replies.requests.single().messages.single().text)
        model.onClear()
        assertTrue(model.state.profile.isEmpty())
    }

    @Test
    fun aProfileThatSaysUnder18IsntUsed() {
        read = ProfileReadOutcome.Read(listOf(ProfileDetail(ProfileDetailKind.AGE, "17", 0), ProfileDetail(ProfileDetailKind.HOBBY, "TEST Skating", 0)))
        val model = viewModel()
        model.onScreenshotsPicked(testPictures(1))

        model.onReadProfile()

        assertEquals(ChatNotice.Under18, model.state.chatNotice)
        assertTrue(model.state.profile.isEmpty())
        show(model)
        composeRule.onNodeWithTag(ReplyScreenTags.CHAT_PROBLEM).performScrollTo().assertIsDisplayed()
    }
}
