package app.parlance.core.designsystem.adaptive

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.window.core.layout.WindowSizeClass
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pane layouts for the Galaxy Z Fold8's screens, from Material 3 adaptive window size classes, on
 * Android 17 (SDK 37) with Robolectric. The qualifiers are the screens' sizes in dp (issue #28).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PaneLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun paneLayoutOfThisWindow(): PaneLayout {
        var paneLayout: PaneLayout? = null
        composeRule.setContent { paneLayout = currentPaneLayout() }
        return composeRule.runOnIdle { checkNotNull(paneLayout) }
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun theCoverScreenGetsOneColumn() {
        assertEquals(PaneLayout.ONE_PANE, paneLayoutOfThisWindow())
    }

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun theCoverScreenTurnedSidewaysGetsTwoPanes() {
        assertEquals(PaneLayout.TWO_PANE, paneLayoutOfThisWindow())
    }

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun theInnerScreenGetsTwoPanes() {
        assertEquals(PaneLayout.TWO_PANE, paneLayoutOfThisWindow())
    }

    @Test
    @Config(qualifiers = "w979dp-h739dp")
    fun theInnerScreenTurnedSidewaysGetsTwoPanes() {
        assertEquals(PaneLayout.TWO_PANE, paneLayoutOfThisWindow())
    }

    @Test
    fun twoPanesStartAt600DpWide() {
        assertEquals(PaneLayout.ONE_PANE, WindowSizeClass(minWidthDp = 0, minHeightDp = 900).paneLayout())
        assertEquals(PaneLayout.ONE_PANE, WindowSizeClass(minWidthDp = 599, minHeightDp = 900).paneLayout())
        assertEquals(PaneLayout.TWO_PANE, WindowSizeClass(minWidthDp = 600, minHeightDp = 900).paneLayout())
        assertEquals(PaneLayout.TWO_PANE, WindowSizeClass(minWidthDp = 840, minHeightDp = 0).paneLayout())
    }
}
