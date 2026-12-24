package app.parlance.feature.welcome

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.theme.ParlanceTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The welcome screen on the Galaxy Z Fold8's screens, on Android 17 (SDK 37) with Robolectric. The
 * qualifiers are the screens' sizes in dp (issue #28). It's one column everywhere: as wide as the
 * cover screen, and centered at [MaxContentWidth] on wider windows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WelcomeScreenLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun renderScreen() {
        composeRule.setContent {
            ParlanceTheme {
                WelcomeScreen(
                    appName = "Parlance",
                    versionName = "0.1.0",
                    onGetReplyIdeas = {},
                    onOpenPeople = {},
                    sections = listOf(HomeSection("Dates", listOf("Dashboard", "Date ideas", "Safe date").map { HomeLink(it) {} })),
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun bothButtonsFitOnTheSidewaysCoverBeforeScrolling() {
        renderScreen()
        val window = composeRule.onRoot().getBoundsInRoot()
        for (label in listOf("Get reply ideas", "People")) {
            val button = composeRule.onNodeWithText(label).assertIsDisplayed().getBoundsInRoot()
            assertTrue(button.top >= window.top && button.bottom <= window.bottom)
            assertTrue(button.bottom - button.top >= 48.dp)
        }
    }

    private fun showScreen(): Pair<DpRect, DpRect> {
        renderScreen()
        // The screen scrolls, so nothing is cut off on short windows.
        composeRule.onNodeWithTag(WelcomeScreenTags.SCREEN)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        composeRule.onNodeWithText("Parlance").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Confidence. Amplified.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Get reply ideas").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("People").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Version 0.1.0").performScrollTo().assertIsDisplayed()

        val window = composeRule.onRoot().getBoundsInRoot()
        val column = composeRule.onNodeWithTag(WelcomeScreenTags.CONTENT).assertIsDisplayed().getBoundsInRoot()
        val startGap = (column.left - window.left).value
        val endGap = (window.right - column.right).value
        assertTrue("The column should be centered: $startGap dp and $endGap dp to the sides", abs(startGap - endGap) <= 1f)
        return window to column
    }

    private val DpRect.widthDp: Float get() = (right - left).value

    private fun assertFillsTheWidth(window: DpRect, column: DpRect) {
        assertEquals(window.widthDp, column.widthDp, 1f)
    }

    private fun assertIsReadableWidth(column: DpRect) {
        assertEquals(MaxContentWidth.value, column.widthDp, 1f)
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun theCoverScreenShowsOneFullWidthColumn() {
        val (window, column) = showScreen()
        assertFillsTheWidth(window, column)
    }

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun theCoverScreenTurnedSidewaysShowsACenteredColumnThatScrolls() {
        val (_, column) = showScreen()
        assertIsReadableWidth(column)
    }

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun theInnerScreenShowsACenteredColumn() {
        val (_, column) = showScreen()
        assertIsReadableWidth(column)
    }

    @Test
    @Config(qualifiers = "w979dp-h739dp")
    fun theInnerScreenTurnedSidewaysShowsACenteredColumn() {
        val (_, column) = showScreen()
        assertIsReadableWidth(column)
    }
}
