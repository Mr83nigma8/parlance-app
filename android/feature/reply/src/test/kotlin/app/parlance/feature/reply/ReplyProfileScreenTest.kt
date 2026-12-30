package app.parlance.feature.reply

import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.SuggestedFact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val FOLD8_COVER = "w360dp-h780dp-port"
private const val FOLD8_INNER = "w680dp-h760dp-land"

/**
 * UI tests for issue #62 on both Galaxy Z Fold8 cover and inner screen sizes over the real X Vault
 * logic (TEST ONLY unencrypted Robolectric database). All people and messages are TEST DATA.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyProfileScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var testVault: ReplyTestVault
    private lateinit var viewModel: ReplyViewModel
    private lateinit var repository: FakeReplyRepository
    private val captures = ConversationHandoff()
    private val usernames = FakeMyUsernames()

    @Before
    fun setUp() {
        testVault = ReplyTestVault()
    }

    @After
    fun tearDown() {
        testVault.close()
    }

    private fun showScreen(
        outcome: ReplyOutcome = ReplyOutcome.Suggestions(
            suggestions = listOf(ReplySuggestion("TEST DATA How is the brass telescope coming along?", "Uses her hobby.")),
            learnedFacts = listOf(SuggestedFact("favorite_color", "Midnight teal")),
        ),
    ) {
        repository = FakeReplyRepository(outcome)
        viewModel = ReplyViewModel(
            repository = repository,
            chatReader = FakeChatReader(),
            keyboardHandoff = ReplyHandoff(),
            sharedConversations = SharedConversationInbox(),
            capturedConversations = captures,
            keyboardSetup = FakeKeyboardSetup(),
            screenshotPreparer = FakeScreenshotPreparer(),
            myUsernames = usernames,
            chatAreas = FakeChatAreaFrames(),
            vault = testVault.vault,
        )
        composeRule.setContent {
            ParlanceTheme {
                ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = viewModel)
            }
        }
    }

    private fun waitForTag(tag: String) {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = FOLD8_COVER)
    fun coverScreenPickPersonShowsNameAtTopAndOffersStartTheConversationOpener() {
        val ciciId = testVault.seedCici()
        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.CHOOSE_PERSON).performClick()
        waitForTag(ReplyScreenTags.personOption(ciciId.value))
        composeRule.onNodeWithTag(ReplyScreenTags.personOption(ciciId.value)).performScrollTo().performClick()

        waitForTag(ReplyScreenTags.PERSON_BANNER)
        composeRule.onNodeWithTag(ReplyScreenTags.PERSON_BANNER)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText(ReplyTestPeople.CICI_REAL, substring = true)))
            .assert(hasAnyDescendant(hasText(ReplyTestPeople.CICI_HANDLE, substring = true)))
        composeRule.onNodeWithTag(ReplyScreenTags.MASK_PERSON_TOGGLE).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag(ReplyScreenTags.OPENER_HINT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo()
            .assertTextContains("Start the conversation")
            .performClick()

        waitForTag(ReplyScreenTags.suggestion(0))
        assertTrue(repository.requests.single().isOpener)
    }

    @Test
    @Config(qualifiers = FOLD8_COVER)
    fun coverScreenQuickCreatePersonWithUsernameConfirmsAndSelects() {
        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.CHOOSE_PERSON).performClick()
        waitForTag(ReplyScreenTags.PICKER_ADD_PERSON)
        composeRule.onNodeWithTag(ReplyScreenTags.PICKER_ADD_PERSON).performClick()

        waitForTag(ReplyScreenTags.CREATE_NAME)
        composeRule.onNodeWithTag(ReplyScreenTags.CREATE_NAME).performScrollTo().performTextInput("TEST DATA Ottoline Brack")
        composeRule.onNodeWithTag(ReplyScreenTags.CREATE_PLATFORM_OTHER).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CREATE_OTHER_PLATFORM).performScrollTo().performTextInput("Lanternly")
        composeRule.onNodeWithTag(ReplyScreenTags.CREATE_HANDLE).performScrollTo().performTextInput("starlit.quokka")
        composeRule.onNodeWithTag(ReplyScreenTags.CREATE_SUBMIT).performScrollTo().performClick()

        waitForTag(ReplyScreenTags.CONFIRM_LINK_SUBMIT)
        composeRule.onNodeWithTag(ReplyScreenTags.CONFIRM_LINK_SUBMIT).performScrollTo().performClick()

        waitForTag(ReplyScreenTags.PERSON_BANNER)
        composeRule.onNodeWithTag(ReplyScreenTags.PERSON_BANNER)
            .assert(hasAnyDescendant(hasText("TEST DATA Ottoline Brack", substring = true)))
            .assert(hasAnyDescendant(hasText("starlit.quokka", substring = true)))
    }

    @Test
    @Config(qualifiers = FOLD8_INNER)
    fun innerScreenAutoDetectedPersonConfirmedThenStaleBannerAndLearnedFactSave() {
        val ciciId = testVault.seedCici(channel = ReplyTestPeople.SITE_CHANNEL)
        val site = ChatSource("com.android.chrome", "nightowl-social.example")
        usernames.stored = listOf(OwnUsername("nightowl-social.example", "MyOwnerHandle"))
        captures.offer(
            CapturedConversation(
                messages = listOf(
                    CapturedMessage(ReplyTestPeople.CICI_HANDLE, CapturedSender.UNKNOWN),
                    CapturedMessage("TEST DATA My favorite color is midnight teal!", CapturedSender.UNKNOWN),
                    CapturedMessage("MyOwnerHandle", CapturedSender.UNKNOWN),
                    CapturedMessage("TEST DATA That's a great color.", CapturedSender.UNKNOWN),
                ),
                method = CaptureMethod.SCREEN_READING,
                source = site,
                names = listOf(ReplyTestPeople.CICI_HANDLE, "MyOwnerHandle"),
            ),
        )
        showScreen()

        // 1. Auto-detected match waits for confirmation.
        waitForTag(ReplyScreenTags.DETECTED_PERSON)
        composeRule.onNodeWithTag(ReplyScreenTags.CONFIRM_DETECTED_PERSON).performClick()
        waitForTag(ReplyScreenTags.PERSON_BANNER)

        // 2. Get reply ideas -> shows suggestion and learned fact in the right pane.
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        waitForTag(ReplyScreenTags.suggestion(0))
        waitForTag(ReplyScreenTags.LEARNED_FACTS)
        composeRule.onNodeWithTag(ReplyScreenTags.STALE_BANNER).assertDoesNotExist()

        // 3. Save learned fact -> stored unconfirmed in X Vault.
        val factId = viewModel.state.learnedFacts.single().id
        composeRule.onNodeWithTag(ReplyScreenTags.saveLearnedFact(factId)).performScrollTo().performClick()
        waitForTag(ReplyScreenTags.savedLearnedFact(factId))
        val savedFact = testVault.facts(ciciId).single { it.text == "Midnight teal" }
        assertEquals(FactCategory.FAVORITE_COLOR, savedFact.category)
        assertEquals(Provenance.INFERRED, savedFact.provenance)
        assertFalse(savedFact.confirmed)

        // 4. Flip a sender -> stale banner appears with Refresh ideas.
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).performScrollTo().performClick()
        waitForTag(ReplyScreenTags.STALE_BANNER)
        composeRule.onNodeWithTag(ReplyScreenTags.REFRESH_IDEAS).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            // The banner goes first; the request follows once the person has been read again.
            repository.requests.size == 2 &&
                composeRule.onAllNodesWithTag(ReplyScreenTags.STALE_BANNER).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    @Config(qualifiers = FOLD8_COVER)
    fun namesToHideShowsPlainWarningWhenOverLengthOrOverTenNames() {
        showScreen()
        val longName = "Z".repeat(61)
        val elevenNames = (1..11).joinToString(", ") { "Friend$it" }
        composeRule.onNodeWithTag(ReplyScreenTags.NAMES).performScrollTo().performTextInput("$longName, $elevenNames")

        waitForTag(ReplyScreenTags.NAMES_WARNING)
        composeRule.onNodeWithTag(ReplyScreenTags.NAMES_WARNING)
            .assert(hasAnyDescendant(hasText("over 60 characters", substring = true)))
            .assert(hasAnyDescendant(hasText("first 10 names", substring = true)))
    }

    @Test
    @Config(qualifiers = FOLD8_INNER)
    fun savedStateNeverContainsPersonNameHandleFactsOrChat() {
        val ciciId = testVault.seedCici()
        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.CHOOSE_PERSON).performClick()
        waitForTag(ReplyScreenTags.personOption(ciciId.value))
        composeRule.onNodeWithTag(ReplyScreenTags.personOption(ciciId.value)).performScrollTo().performClick()
        waitForTag(ReplyScreenTags.PERSON_BANNER)
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().performTextInput("Them: Secret chat line 99")

        val saved = Bundle()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }
        val secrets = listOf(
            ReplyTestPeople.CICI_REAL,
            ReplyTestPeople.CICI_HANDLE,
            ReplyTestPeople.CICI_HOBBY,
            ReplyTestPeople.CICI_FOOD,
            "Secret chat line 99",
        )
        for (secret in secrets) {
            assertFalse("Saved state leaked '$secret'", saved.mentions(secret))
        }
    }
}
