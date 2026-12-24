package app.parlance.feature.help

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.designsystem.theme.ParlanceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * In-app Help screen tests at Galaxy Z Fold8 cover (`w475dp-h751dp`), cover sideways
 * (`w751dp-h475dp`), and inner (`w739dp-h979dp`) sizes plus fold/unfold (issue #191).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class HelpScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun runBrowseSearchTroubleshootAndOpenFlow() {
        val opened = mutableListOf<HelpTarget>()
        composeRule.setContent {
            ParlanceTheme {
                HelpScreen(
                    onBack = {},
                    onOpen = { opened += it },
                )
            }
        }
        composeRule.waitForIdle()

        // Default page shows Reply ideas with privacy sections and Open button
        composeRule.onNodeWithTag(HelpTags.DETAIL_CARD).performScrollTo()
            .assert(hasAnyDescendant(hasText("Reply ideas", substring = true)))
        composeRule.onNodeWithTag(HelpTags.LEAVES_PHONE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(HelpTags.NEVER_LEAVES_PHONE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(HelpTags.OPEN_FEATURE).performScrollTo().performClick()
        assertEquals(listOf(HelpTarget.REPLY), opened)

        // Switch to "Something isn't working", open restricted settings, and tap Open Settings
        composeRule.onNodeWithTag(HelpTags.TAB_TROUBLESHOOTING).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HelpTags.troubleshootingItem("restricted_settings"))
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HelpTags.DETAIL_CARD).performScrollTo()
            .assert(hasAnyDescendant(hasText("Allow restricted settings", substring = true)))
        composeRule.onNodeWithTag(HelpTags.OPEN_FEATURE).performScrollTo().performClick()
        assertEquals(listOf(HelpTarget.REPLY, HelpTarget.SETTINGS), opened)

        // Search finds features and troubleshooting entries across tabs
        composeRule.onNodeWithTag(HelpTags.SEARCH_INPUT).performScrollTo().performTextInput("Safe date")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HelpTags.featureItem(HelpTarget.SAFE_DATE))
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HelpTags.OPEN_FEATURE).performScrollTo().performClick()
        assertEquals(listOf(HelpTarget.REPLY, HelpTarget.SETTINGS, HelpTarget.SAFE_DATE), opened)
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenBrowseSearchTroubleshootAndOpen() = runBrowseSearchTroubleshootAndOpenFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysBrowseSearchTroubleshootAndOpen() = runBrowseSearchTroubleshootAndOpenFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenBrowseSearchTroubleshootAndOpen() = runBrowseSearchTroubleshootAndOpenFlow()

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsSearchQueryAndSelectedHelpPage() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        composeRule.setContent {
            ParlanceTheme {
                HelpScreen(onBack = {}, onOpen = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HelpTags.SEARCH_INPUT).performScrollTo().performTextInput("keyboard")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HelpTags.troubleshootingItem("keyboard_not_switching_back"))
            .performScrollTo().performClick()
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HelpTags.SEARCH_INPUT).performScrollTo()
            .assertTextContains("keyboard", substring = true)
        composeRule.onNodeWithTag(HelpTags.DETAIL_CARD).performScrollTo()
            .assert(hasAnyDescendant(hasText("The keyboard isn't switching back", substring = true)))
    }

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
