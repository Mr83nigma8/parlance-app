package app.parlance

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation3.runtime.NavKey
import app.parlance.feature.planfinder.PlanFinderRoute
import app.parlance.feature.reply.ReplyRoute
import app.parlance.feature.reply.ReplyScreenTags
import app.parlance.feature.settings.SettingsRoute
import app.parlance.feature.welcome.WelcomeRoute
import app.parlance.navigation.PlanChatHandoff
import app.parlance.navigation.popParlanceBackStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. Ensures private chats handed to Plan finder are dropped on system Back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class PlanHandoffPrivacyTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun poppingPlanFinderClearsPendingChatAndToStringHidesText() {
        val handoff = PlanChatHandoff()
        handoff.offer("TEST DATA Secret coffee chat Friday 7pm")
        assertFalse(handoff.toString().contains("Secret"))
        assertFalse(handoff.toString().contains("coffee"))

        val backStack = mutableListOf<NavKey>(WelcomeRoute, ReplyRoute, PlanFinderRoute)
        var exits = 0
        popParlanceBackStack(backStack, handoff) { exits++ }

        assertNull("Leaving Plan finder must drop the pending chat from memory", handoff.text)
        assertEquals(listOf<NavKey>(WelcomeRoute, ReplyRoute), backStack)
        assertEquals(0, exits)

        val rootStack = mutableListOf<NavKey>(SettingsRoute)
        popParlanceBackStack(rootStack, handoff) { exits++ }
        assertEquals(1, exits)
    }

    @Test
    fun systemBackFromPlanFinderReturnsCleanlyAndWelcomePlanFinderStartsBlank() {
        composeRule.onNodeWithText("Get reply ideas").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .performTextInput("Them: Ramen Saturday at 8pm")
        composeRule.onNodeWithTag(ReplyScreenTags.FIND_PLAN).performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Ramen Saturday at 8pm", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // System Back leaves Plan finder back to Reply.
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).assertExists()

        // System Back again to Welcome, then open Plan finder fresh: old chat must not appear.
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.onNodeWithText("Plan finder").performScrollTo().performClick()
        composeRule.onNodeWithText("Plan finder").assertIsDisplayed()
        composeRule.onNodeWithText("Ramen Saturday at 8pm", substring = true).assertDoesNotExist()
    }
}
