package app.parlance.feature.welcome

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
                    onGetReplyIdeas = {},
                    onOpenPeople = {},
                )
            }
        }

        composeRule.onNodeWithText("Parlance").assertIsDisplayed()
        composeRule.onNodeWithText("Confidence. Amplified.").assertIsDisplayed()
        composeRule.onNodeWithText("Version 0.1.0").assertIsDisplayed()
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
                    onGetReplyIdeas = { opened++ },
                    onOpenPeople = {},
                )
            }
        }

        composeRule.onNodeWithText("Get reply ideas").assertIsDisplayed().performClick()

        assertEquals(1, opened)
    }

    @Test
    fun whatsComingUpShowsWithWhatHeCouldDo() {
        val done = mutableListOf<String>()
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    versionName = "0.1.0",
                    onGetReplyIdeas = {},
                    onOpenPeople = {},
                    notes = listOf(
                        HomeNote("TEST How did it go?", "TEST Tacos", { done += "open" }, "Write to them", { done += "write" }, onDismiss = { done += "dismiss" }),
                        HomeNote("TEST Call the vet", "Today", { done += "second" }),
                    ),
                )
            }
        }

        composeRule.onNodeWithTag(WelcomeScreenTags.COMING_UP).performScrollTo()
        composeRule.onNodeWithTag(WelcomeScreenTags.noteAction(0)).performScrollTo().performClick()
        composeRule.onNodeWithTag(WelcomeScreenTags.noteDone(0)).performClick()
        composeRule.onNodeWithTag(WelcomeScreenTags.noteAction(1)).assertDoesNotExist()
        composeRule.onNodeWithTag(WelcomeScreenTags.note(1)).performScrollTo().performClick()

        assertEquals(listOf("write", "dismiss", "second"), done)
    }

    @Test
    fun thePeopleButtonOpensPeople() {
        var opened = 0
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    versionName = "0.1.0",
                    onGetReplyIdeas = {},
                    onOpenPeople = { opened++ },
                )
            }
        }
        composeRule.onNodeWithText("People").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }
}
