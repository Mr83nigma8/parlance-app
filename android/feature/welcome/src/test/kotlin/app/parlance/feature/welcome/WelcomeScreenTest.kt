package app.parlance.feature.welcome

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.parlance.core.common.BuildEdition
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
    fun showsTheNameTaglineAndPlaySafeBuild() {
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    edition = BuildEdition.PLAY_SAFE,
                    versionName = "0.1.0",
                    onGetReplyIdeas = {},
                )
            }
        }

        composeRule.onNodeWithText("Parlance").assertIsDisplayed()
        composeRule.onNodeWithText("Confidence. Amplified.").assertIsDisplayed()
        composeRule.onNodeWithText("Play-safe version, version 0.1.0").assertIsDisplayed()
    }

    @Test
    fun namesTheFullBuild() {
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance Full",
                    edition = BuildEdition.FULL,
                    versionName = "0.1.0-full",
                    onGetReplyIdeas = {},
                )
            }
        }

        composeRule.onNodeWithText("Parlance Full").assertIsDisplayed()
        composeRule.onNodeWithText("Full version, version 0.1.0-full").assertIsDisplayed()
    }

    @Test
    fun theReplyButtonOpensReplyIdeas() {
        var opened = 0
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    edition = BuildEdition.PLAY_SAFE,
                    versionName = "0.1.0",
                    onGetReplyIdeas = { opened++ },
                )
            }
        }

        composeRule.onNodeWithText("Get reply ideas").assertIsDisplayed().performClick()

        assertEquals(1, opened)
    }
}
