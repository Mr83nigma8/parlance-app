package app.parlance

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Parlance is one app with every feature (issue #39): no Play-safe and Full versions, and no code
 * left over from them (issue #44).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class OneVersionTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun theWelcomeScreenShowsOnlyTheVersionNumber() {
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})").assertExists()
            composeRule.onAllNodesWithText("version", substring = true, ignoreCase = true).assertCountEquals(1)
        }
    }

    @Test
    fun theAppUsesTheParlancePackageAndTestBuildsAddDebug() {
        val expected = if (BuildConfig.BUILD_TYPE == "debug") "app.parlance.debug" else "app.parlance"
        assertEquals(expected, BuildConfig.APPLICATION_ID)
    }

    @Test
    fun theAppIsCalledParlance() {
        assertEquals("Parlance", RuntimeEnvironment.getApplication().getString(R.string.app_name))
    }
}
