package app.parlance.feature.welcome

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.parlance.core.designsystem.theme.ParlanceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renders the welcome screen on the JVM with Robolectric, on Android 17 (SDK 37). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WelcomeScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showsTheNameTaglineAndOnlyTheVersion() {
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    versionName = "0.1.0",
                    buildNumber = 45,
                    onGetReplyIdeas = {},
                    onOpenPeople = {},
                )
            }
        }

        composeRule.onNodeWithText("Parlance").assertIsDisplayed()
        composeRule.onNodeWithText("Confidence. Amplified.").assertIsDisplayed()
        // The build number tells builds apart (issue #56).
        composeRule.onNodeWithText("Version 0.1.0 (build 45)").assertIsDisplayed()
        // There is one app (issue #39), so no "Full version" or "Play-safe version" label (issue #44).
        composeRule.onAllNodesWithText("version", substring = true, ignoreCase = true).assertCountEquals(1)
    }

    @Test
    fun theReplyButtonOpensReplyIdeas() {
        var opened = 0
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    versionName = "0.1.0",
                    buildNumber = 45,
                    onGetReplyIdeas = { opened++ },
                    onOpenPeople = {},
                )
            }
        }

        composeRule.onNodeWithText("Get reply ideas").assertIsDisplayed().performClick()

        assertEquals(1, opened)
    }

    @Test
    fun thePeopleButtonOpensPeople() {
        var opened = 0
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    versionName = "0.1.0",
                    buildNumber = 45,
                    onGetReplyIdeas = {},
                    onOpenPeople = { opened++ },
                )
            }
        }
        composeRule.onNodeWithText("People").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }
}
