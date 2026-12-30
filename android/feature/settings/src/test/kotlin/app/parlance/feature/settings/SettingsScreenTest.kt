package app.parlance.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.GeminiApiKey
import app.parlance.core.gateway.KeyTestResult
import app.parlance.core.gateway.StoredKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Settings on the JVM with Robolectric, on Android 17 (SDK 37), at the Galaxy Z Fold8's cover and
 * inner screen sizes. The key store and the key test are test fakes; the daily cap is the real one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SettingsScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val keyStore = FakeGeminiKeyStore()
    private val capStorage = InMemoryCapStorage()
    private val cap = DailyRequestCap(capStorage)
    private val tester = FakeKeyTester()
    private val keyboards = FakeKeyboardSetup()
    private val assist = FakeAssistSetup()
    private val appLock = FakeAppLock()

    private fun showScreen(): SettingsViewModel {
        val viewModel = SettingsViewModel(keyStore, cap, tester, keyboards, assist, FakeMyUsernames(), appLock)
        composeRule.setContent {
            ParlanceTheme {
                SettingsScreen(onBack = {}, viewModel = viewModel, writer = {})
            }
        }
        return viewModel
    }

    private fun withSavedKey() {
        keyStore.stored = StoredKey.Present(GeminiApiKey.fromPasted(TEST_KEY_TEXT)!!)
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag)

    private fun tap(tag: String) {
        node(tag).performScrollTo().performClick()
    }

    @Test
    fun withoutAKeyItAsksForOneAndSavesItEncrypted() {
        val viewModel = showScreen()
        node(SettingsScreenTags.KEY_STATUS).assertTextEquals("No key saved yet.")
        node(SettingsScreenTags.SAVE_KEY).assertIsNotEnabled()

        node(SettingsScreenTags.KEY_INPUT).performScrollTo().performTextInput(TEST_KEY_TEXT)
        tap(SettingsScreenTags.SAVE_KEY)

        node(SettingsScreenTags.KEY_STATUS).assertTextEquals("Saved key ending in 1234")
        node(SettingsScreenTags.KEY_INPUT).assertDoesNotExist()
        assertEquals("1234", (keyStore.stored as StoredKey.Present).key.lastFour)
        assertEquals("The typed key is forgotten once saved", "", viewModel.state.keyInput)
        assertFalse(TEST_KEY_TEXT in viewModel.state.toString())
    }

    @Test
    fun theKeyIsTypedIntoAPasswordField() {
        showScreen()
        node(SettingsScreenTags.KEY_INPUT).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
    }

    @Test
    fun textThatIsNotAKeyIsRefusedBeforeAnythingIsSaved() {
        showScreen()

        node(SettingsScreenTags.KEY_INPUT).performScrollTo().performTextInput("my key is below")
        tap(SettingsScreenTags.SAVE_KEY)

        node(SettingsScreenTags.KEY_PROBLEM)
            .assertTextEquals("That doesn't look like an API key. Copy the whole key from AI Studio and try again.")
        assertEquals(StoredKey.Missing, keyStore.stored)
    }

    @Test
    fun pasteTakesTheKeyFromTheClipboard() {
        showScreen()
        composeRule.runOnUiThread {
            composeRule.activity.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("key", "  $TEST_KEY_TEXT\n"))
        }

        tap(SettingsScreenTags.PASTE_KEY)
        node(SettingsScreenTags.SAVE_KEY).assertIsEnabled()
        tap(SettingsScreenTags.SAVE_KEY)

        node(SettingsScreenTags.KEY_STATUS).assertTextEquals("Saved key ending in 1234")
    }

    @Test
    fun aKeyThatCantBeSavedSaysSo() {
        keyStore.saveWorks = false
        showScreen()

        node(SettingsScreenTags.KEY_INPUT).performScrollTo().performTextInput(TEST_KEY_TEXT)
        tap(SettingsScreenTags.SAVE_KEY)

        node(SettingsScreenTags.KEY_PROBLEM).assertTextEquals("The key couldn't be saved. Try again.")
    }

    @Test
    fun testingTheKeyReportsWhatGeminiSaidInPlainWords() {
        withSavedKey()
        showScreen()
        val cases = listOf(
            KeyTestResult.Works to "The key works: Gemini answered.",
            KeyTestResult.KeyRejected to "Gemini didn't accept this key. Copy it again from the API keys page in AI Studio, or make a new key there.",
            KeyTestResult.QuotaExhausted to "Gemini says this key is out of quota or credit, or billing isn't set up for it. Check aistudio.google.com/billing.",
            KeyTestResult.NoConnection to "Couldn't reach Gemini. Check your internet connection and try again.",
            KeyTestResult.NeedsUpdate to "Gemini refused Parlance's request, so Parlance needs an update. Tell Claude what happened.",
            KeyTestResult.Unavailable to "Gemini isn't answering right now. Try again in a moment.",
            KeyTestResult.KeyUnreadable to "Parlance can't read the saved key. Paste your key again.",
            KeyTestResult.NoKey to "Save a key first.",
            KeyTestResult.DailyLimitReached(1) to "Today's limit of 1 request is used up, so nothing was sent. Raise the limit below, or try again tomorrow.",
            KeyTestResult.DailyLimitReached(50) to "Today's limit of 50 requests is used up, so nothing was sent. Raise the limit below, or try again tomorrow.",
        )
        for ((result, text) in cases) {
            tester.result = result
            tap(SettingsScreenTags.TEST_KEY)
            node(SettingsScreenTags.TEST_RESULT).performScrollTo().assertTextEquals(text)
        }
        assertEquals(cases.size, tester.tests)
    }

    @Test
    fun replaceShowsTheFieldAgainAndCancelKeepsTheSavedKey() {
        withSavedKey()
        showScreen()
        node(SettingsScreenTags.KEY_INPUT).assertDoesNotExist()

        tap(SettingsScreenTags.REPLACE_KEY)
        node(SettingsScreenTags.KEY_INPUT).performScrollTo().performTextInput("TEST-ONLY-unsaved-key-9999")
        tap(SettingsScreenTags.CANCEL_REPLACE)

        node(SettingsScreenTags.KEY_INPUT).assertDoesNotExist()
        node(SettingsScreenTags.KEY_STATUS).assertTextEquals("Saved key ending in 1234")
    }

    @Test
    fun removeAsksFirstThenForgetsTheKey() {
        withSavedKey()
        showScreen()

        tap(SettingsScreenTags.REMOVE_KEY)
        composeRule.onNodeWithText("Remove the key?").assertIsDisplayed()
        node(SettingsScreenTags.CONFIRM_REMOVE).performClick()

        node(SettingsScreenTags.KEY_STATUS).assertTextEquals("No key saved yet.")
        assertTrue(keyStore.removed)
    }

    @Test
    fun anUnreadableKeyCanBeReplacedOrRemoved() {
        keyStore.stored = StoredKey.Unreadable
        showScreen()

        node(SettingsScreenTags.KEY_STATUS).assertTextContains("can't read the saved key", substring = true)
        node(SettingsScreenTags.KEY_INPUT).assertExists()
        node(SettingsScreenTags.REMOVE_KEY).assertExists()
    }

    @Test
    fun theDailyLimitShowsTodaysUseAndCanBeChanged() {
        cap.tryUse()
        showScreen()
        node(SettingsScreenTags.USAGE).assertTextEquals("Used today: 1 of 50")

        node(SettingsScreenTags.LIMIT_INPUT).performScrollTo().performTextReplacement("20")
        tap(SettingsScreenTags.SAVE_LIMIT)

        node(SettingsScreenTags.USAGE).assertTextEquals("Used today: 1 of 20")
        node(SettingsScreenTags.LIMIT_MESSAGE).assertTextEquals("Saved.")
        assertEquals(20, cap.status().limit)

        node(SettingsScreenTags.LIMIT_INPUT).performScrollTo().performTextReplacement("0")
        tap(SettingsScreenTags.SAVE_LIMIT)
        node(SettingsScreenTags.LIMIT_MESSAGE).assertTextEquals("Enter a number from 1 to 1000.")
        assertEquals(20, cap.status().limit)
    }

    @Test
    fun privacyIsExplained() {
        showScreen()
        node(SettingsScreenTags.PRIVACY).performScrollTo()
        composeRule.onNodeWithText("Google doesn't use your messages to improve its products", substring = true).assertExists()
        composeRule.onNodeWithText("only when you ask for reply ideas", substring = true).assertExists()
        // Screenshots (issue #51): sent only on a tap, and names in them can't be masked.
        composeRule.onNodeWithText("go to Gemini only when you tap Read screenshots", substring = true).assertExists()
        composeRule.onNodeWithText("can't hide names in a screenshot", substring = true).assertExists()
    }

    @Test
    fun theMainKeyboardIsChosenFromTheTurnedOnKeyboards() {
        showScreen()
        node(SettingsScreenTags.KEYBOARD_STATUS).performScrollTo().assertTextEquals("Parlance Keyboard is on.")
        node(SettingsScreenTags.OPEN_KEYBOARD_LIST).assertDoesNotExist()
        node(SettingsScreenTags.mainKeyboard(TEST_SAMSUNG_KEYBOARD.id)).performScrollTo().assertIsNotSelected()

        tap(SettingsScreenTags.mainKeyboard(TEST_GBOARD.id))

        assertEquals(TEST_GBOARD.id, keyboards.main)
        node(SettingsScreenTags.mainKeyboard(TEST_GBOARD.id)).assertIsSelected()
        node(SettingsScreenTags.mainKeyboard(TEST_SAMSUNG_KEYBOARD.id)).assertIsNotSelected()
        composeRule.onNodeWithText("Gboard").assertIsDisplayed()
    }

    @Test
    fun whenParlanceKeyboardIsOffSettingsOpensThePhonesKeyboardList() {
        keyboards.parlanceOn = false
        showScreen()
        node(SettingsScreenTags.KEYBOARD_STATUS).performScrollTo()
            .assertTextContains("Parlance Keyboard is off.", substring = true)

        tap(SettingsScreenTags.OPEN_KEYBOARD_LIST)

        val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, opened.action)
    }

    @Test
    fun aMainKeyboardThatWasTurnedOffAsksForANewChoice() {
        keyboards.choices = listOf(TEST_SAMSUNG_KEYBOARD)
        keyboards.main = TEST_GBOARD.id
        showScreen()

        node(SettingsScreenTags.MAIN_KEYBOARD_MESSAGE).performScrollTo()
            .assertTextEquals("The keyboard you chose is turned off. Choose another one.")
        node(SettingsScreenTags.mainKeyboard(TEST_SAMSUNG_KEYBOARD.id)).assertIsNotSelected()
    }

    @Test
    fun withNoOtherKeyboardTurnedOnSettingsSaysSo() {
        keyboards.choices = emptyList()
        showScreen()

        node(SettingsScreenTags.MAIN_KEYBOARD_MESSAGE).performScrollTo()
            .assertTextEquals("No other keyboard is turned on. Turn one on in your phone's keyboard list.")
    }

    @Test
    fun theKeyboardsAreReadAgainWhenTheOwnerComesBack() {
        keyboards.parlanceOn = false
        showScreen()
        node(SettingsScreenTags.OPEN_KEYBOARD_LIST).performScrollTo().assertExists()

        // The owner goes to the phone's keyboard list, turns Parlance Keyboard on, and comes back.
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        keyboards.parlanceOn = true
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        node(SettingsScreenTags.KEYBOARD_STATUS).performScrollTo().assertTextEquals("Parlance Keyboard is on.")
        node(SettingsScreenTags.OPEN_KEYBOARD_LIST).assertDoesNotExist()
    }

    @Test
    fun theBubbleSectionSaysWhatIsMissingAndOpensThePhonesScreens() {
        showScreen()

        node(SettingsScreenTags.BUBBLE_SWITCH).performScrollTo().assert(isOn(true))
        node(SettingsScreenTags.BUBBLE_STATUS)
            .assertTextEquals("The bubble is on, but it can't show until you allow Appear on top (below).")
        node(SettingsScreenTags.SCREEN_READING_STATUS).performScrollTo().assertTextContains("Screen reading is off.", substring = true)
        node(SettingsScreenTags.APPEAR_ON_TOP_STATUS).performScrollTo().assertTextContains("isn't allowed yet", substring = true)
        composeRule.onNodeWithText("Restricted setting", substring = true).performScrollTo().assertIsDisplayed()

        val opened = shadowOf(RuntimeEnvironment.getApplication())
        tap(SettingsScreenTags.OPEN_SCREEN_READING)
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened.nextStartedActivity.action)
        tap(SettingsScreenTags.OPEN_APP_INFO)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.nextStartedActivity.action)
        tap(SettingsScreenTags.OPEN_APPEAR_ON_TOP)
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, opened.nextStartedActivity.action)
    }

    @Test
    fun comingBackAfterAllowingBothShowsTheBubble() {
        showScreen()
        node(SettingsScreenTags.OPEN_APPEAR_ON_TOP).performScrollTo().assertExists()

        // The owner turns on screen reading and allows Appear on top, then comes back.
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        assist.screenReadingOn = true
        assist.canAppearOnTop = true
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        assertTrue("The wanted bubble appears once it's allowed", assist.showing)
        node(SettingsScreenTags.SCREEN_READING_STATUS).performScrollTo().assertTextEquals("Screen reading is on.")
        node(SettingsScreenTags.APPEAR_ON_TOP_STATUS).performScrollTo().assertTextEquals("Appear on top is allowed.")
        node(SettingsScreenTags.BUBBLE_STATUS).performScrollTo().assertTextContains("The bubble is on.", substring = true)
        for (tag in listOf(SettingsScreenTags.OPEN_SCREEN_READING, SettingsScreenTags.OPEN_APP_INFO, SettingsScreenTags.OPEN_APPEAR_ON_TOP)) {
            node(tag).assertDoesNotExist()
        }
    }

    @Test
    fun theSwitchTurnsTheBubbleOffAndOn() {
        assist.screenReadingOn = true
        assist.canAppearOnTop = true
        showScreen()

        tap(SettingsScreenTags.BUBBLE_SWITCH)

        assertFalse(assist.wantsBubble)
        assertFalse(assist.showing)
        node(SettingsScreenTags.BUBBLE_SWITCH).assert(isOn(false))
        node(SettingsScreenTags.BUBBLE_STATUS).assertTextEquals("The bubble is off.")

        tap(SettingsScreenTags.BUBBLE_SWITCH)

        assertTrue(assist.wantsBubble)
        assertTrue(assist.showing)
        node(SettingsScreenTags.BUBBLE_SWITCH).assert(isOn(true))
    }

    @Test
    fun repliesOpenBesideTheChatUntilHeTurnsThatOff() {
        showScreen()
        node(SettingsScreenTags.BESIDE_SWITCH).performScrollTo().assert(isOn(true))

        tap(SettingsScreenTags.BESIDE_SWITCH)

        assertFalse(assist.beside)
        node(SettingsScreenTags.BESIDE_SWITCH).assert(isOn(false))
    }

    @Test
    fun theBubbleTakesPicturesUntilHeWantsOnlyTheWords() {
        showScreen()
        node(SettingsScreenTags.PICTURES_SWITCH).performScrollTo().assert(isOn(true))

        tap(SettingsScreenTags.PICTURES_SWITCH)

        assertFalse(assist.pictures)
        node(SettingsScreenTags.PICTURES_SWITCH).assert(isOn(false))
    }

    @Test
    fun heChecksThePicturesUntilHeWantsToGoStraightToIdeas() {
        showScreen()
        node(SettingsScreenTags.STRAIGHT_SWITCH).performScrollTo().assert(isOn(false))
        tap(SettingsScreenTags.STRAIGHT_SWITCH)
        assertTrue(assist.straight)

        // Without pictures there's nothing to check.
        tap(SettingsScreenTags.PICTURES_SWITCH)
        node(SettingsScreenTags.STRAIGHT_SWITCH).assertDoesNotExist()
    }

    @Test
    fun theLockIsOffUntilHeTurnsItOn() {
        showScreen()
        node(SettingsScreenTags.LOCK_SWITCH).performScrollTo().assert(isOn(false))

        tap(SettingsScreenTags.LOCK_SWITCH)
        assertTrue(appLock.isOn)
        node(SettingsScreenTags.LOCK_SWITCH).assert(isOn(true))

        tap(SettingsScreenTags.LOCK_SWITCH)
        assertFalse(appLock.isOn)
    }

    @Test
    fun aPhoneWithoutAScreenLockHasNothingToAskFor() {
        appLock.canTurnOn = false
        showScreen()

        node(SettingsScreenTags.LOCK_SWITCH).performScrollTo().assertIsNotEnabled()
    }

    private fun isOn(on: Boolean) = SemanticsMatcher.expectValue(
        SemanticsProperties.ToggleableState,
        if (on) ToggleableState.On else ToggleableState.Off,
    )

    @Test
    @Config(qualifiers = COVER)
    fun theCoverScreenShowsOneColumn() {
        withSavedKey()
        showScreen()

        node(SettingsScreenTags.ONE_PANE).assertIsDisplayed()
        node(SettingsScreenTags.KEY_PANE).assertDoesNotExist()
        node(SettingsScreenTags.USAGE_PANE).assertDoesNotExist()
        val tags = listOf(
            SettingsScreenTags.TEST_KEY,
            SettingsScreenTags.USAGE,
            SettingsScreenTags.SAVE_LIMIT,
            SettingsScreenTags.mainKeyboard(TEST_GBOARD.id),
            SettingsScreenTags.BUBBLE_SWITCH,
            SettingsScreenTags.OPEN_SCREEN_READING,
            SettingsScreenTags.OPEN_APPEAR_ON_TOP,
            SettingsScreenTags.PRIVACY,
        )
        for (tag in tags) {
            node(tag).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = INNER)
    fun theInnerScreenShowsTheKeyAndTheLimitSideBySide() = assertTwoPanes()

    @Test
    @Config(qualifiers = INNER_SIDEWAYS)
    fun theInnerScreenTurnedSidewaysShowsTwoPanes() = assertTwoPanes()

    private fun assertTwoPanes() {
        withSavedKey()
        showScreen()

        node(SettingsScreenTags.ONE_PANE).assertDoesNotExist()
        val key = node(SettingsScreenTags.KEY_PANE).assertIsDisplayed().getBoundsInRoot()
        val usage = node(SettingsScreenTags.USAGE_PANE).assertIsDisplayed().getBoundsInRoot()
        assertTrue("The panes should be side by side: $key, $usage", key.right <= usage.left)
        node(SettingsScreenTags.TEST_KEY).performScrollTo().assertIsDisplayed()
        node(SettingsScreenTags.SAVE_LIMIT).performScrollTo().assertIsDisplayed()
        val keyboard = node(SettingsScreenTags.KEYBOARD).performScrollTo().assertIsDisplayed().getBoundsInRoot()
        assertTrue("Parlance Keyboard's section should be in the second pane: $keyboard", keyboard.left >= usage.left)
        val bubble = node(SettingsScreenTags.ASSIST).performScrollTo().assertIsDisplayed().getBoundsInRoot()
        assertTrue("The bubble's section should be in the second pane: $bubble", bubble.left >= usage.left)
        node(SettingsScreenTags.OPEN_APPEAR_ON_TOP).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun savedStateNeverHoldsTheTypedKey() {
        showScreen()
        node(SettingsScreenTags.KEY_INPUT).performScrollTo().performTextInput(TEST_KEY_TEXT)

        assertFalse("Saved state holds the typed key", savedState().mentions(TEST_KEY_TEXT))
    }

    @Test
    fun savedStateNeverHoldsTheSavedKey() {
        showScreen()
        node(SettingsScreenTags.KEY_INPUT).performScrollTo().performTextInput(TEST_KEY_TEXT)
        tap(SettingsScreenTags.SAVE_KEY)
        node(SettingsScreenTags.KEY_STATUS).assertTextEquals("Saved key ending in 1234")

        assertFalse("Saved state holds the saved key", savedState().mentions(TEST_KEY_TEXT))
    }

    /** The activity's saved state, as Android would write it. The last step of a test: nothing works after it. */
    private fun savedState(): Bundle {
        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }
        return saved
    }

    private companion object {
        // The Galaxy Z Fold8's screens as window sizes in dp (issue #28).
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"
        const val INNER_SIDEWAYS = "w979dp-h739dp"
    }
}
