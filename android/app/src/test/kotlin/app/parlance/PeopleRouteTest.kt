package app.parlance

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * People is reachable from the welcome screen, and Back returns from it (issue #56), in the real
 * app with its real X Vault. On the JVM, SQLCipher's native library can't load, so the vault can't
 * open here: People must say so, with Try again, instead of crashing. The People screens themselves
 * are tested in :feature:connections, on the vault's TEST ONLY unencrypted database.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PeopleRouteTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun peopleOpensFromTheWelcomeScreenAndBackReturns() {
        composeRule.onNodeWithText("People").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("People").assertIsDisplayed()
        composeRule.onNodeWithText("Get reply ideas").assertDoesNotExist()

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }

        composeRule.onNodeWithText("Get reply ideas").assertIsDisplayed()
    }
}
