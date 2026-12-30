package app.parlance.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.parlance.core.common.OwnUsername
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.DailyRequestCap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * My usernames in Settings (issue #61), on the Galaxy Z Fold8's cover and inner screens (Android 17,
 * Robolectric). The store is a test fake; every username here is invented.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class UsernamesSettingsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val usernames = FakeMyUsernames()

    private fun showScreen(): SettingsViewModel {
        val viewModel = SettingsViewModel(
            FakeGeminiKeyStore(),
            DailyRequestCap(InMemoryCapStorage()),
            FakeKeyTester(),
            FakeKeyboardSetup(),
            FakeAssistSetup(),
            usernames,
        )
        composeRule.setContent {
            ParlanceTheme {
                SettingsScreen(onBack = {}, viewModel = viewModel, writer = {})
            }
        }
        return viewModel
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo()

    private fun addChangeAndRemoveAUsername() {
        node(SettingsScreenTags.SAVE_USERNAME).assertIsNotEnabled()
        node(SettingsScreenTags.PLATFORM_INPUT).performTextInput("nightowl-social.example")
        node(SettingsScreenTags.USERNAME_INPUT).performTextInput("NightOwl_88")
        node(SettingsScreenTags.SAVE_USERNAME).performClick()

        node(SettingsScreenTags.username(0))
            .assert(hasAnyDescendant(hasText("NightOwl_88")))
            .assert(hasAnyDescendant(hasText("nightowl-social.example")))
        assertEquals(listOf(OwnUsername("nightowl-social.example", "NightOwl_88")), usernames.stored)

        node(SettingsScreenTags.editUsername(0)).performClick()
        node(SettingsScreenTags.USERNAME_INPUT).performTextReplacement("NightOwl_99")
        node(SettingsScreenTags.SAVE_USERNAME).performClick()

        assertEquals(listOf(OwnUsername("nightowl-social.example", "NightOwl_99")), usernames.stored)
        composeRule.onNodeWithTag(SettingsScreenTags.CANCEL_USERNAME_EDIT).assertDoesNotExist()

        node(SettingsScreenTags.removeUsername(0)).performClick()

        assertEquals(emptyList<OwnUsername>(), usernames.stored)
        composeRule.onNodeWithTag(SettingsScreenTags.username(0)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun onTheCoverScreenUsernamesAreAddedChangedAndRemoved() {
        showScreen()

        composeRule.onNodeWithTag(SettingsScreenTags.ONE_PANE).assertIsDisplayed()
        addChangeAndRemoveAUsername()
    }

    @Test
    @Config(qualifiers = INNER)
    fun onTheInnerScreenUsernamesSitInTheSecondPane() {
        showScreen()

        composeRule.onNode(hasTestTag(SettingsScreenTags.USERNAMES) and hasAnyAncestor(hasTestTag(SettingsScreenTags.USAGE_PANE)))
            .performScrollTo()
            .assertIsDisplayed()
        addChangeAndRemoveAUsername()
    }

    @Test
    fun anOverlongUsernameIsRefusedAndNothingIsSaved() {
        showScreen()

        node(SettingsScreenTags.PLATFORM_INPUT).performTextInput("Example Chat")
        node(SettingsScreenTags.USERNAME_INPUT).performTextInput("x".repeat(41))
        node(SettingsScreenTags.SAVE_USERNAME).performClick()

        node(SettingsScreenTags.USERNAMES_PROBLEM).assertTextContains("at most 40", substring = true)
        assertEquals(emptyList<OwnUsername>(), usernames.stored)
    }

    @Test
    fun usernamesThatCantBeReadAreSaidAndNeverWrittenOver() {
        usernames.stored = null
        showScreen()

        node(SettingsScreenTags.USERNAMES_PROBLEM).assertIsDisplayed()
        composeRule.onNodeWithTag(SettingsScreenTags.SAVE_USERNAME).assertDoesNotExist()
    }

    @Test
    fun usernamesNeverAppearInTheScreensState() {
        usernames.stored = listOf(OwnUsername("nightowl-social.example", "NightOwl_88"))

        val viewModel = showScreen()

        node(SettingsScreenTags.username(0)).assert(hasAnyDescendant(hasText("NightOwl_88")))
        assertFalse(viewModel.state.toString().contains("NightOwl"))
    }

    private companion object {
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"
    }
}
