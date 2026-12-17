package app.parlance.core.designsystem.adaptive

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

/**
 * How many panes a screen shows. Screens read this instead of checking for a device, so the
 * Galaxy Z Fold8's cover screen, its inner screen and any other window get a layout that fits,
 * and folding or unfolding the phone switches it.
 */
enum class PaneLayout {
    /** One column, for windows narrower than 600 dp, such as the Fold8's cover screen held upright. */
    ONE_PANE,

    /**
     * Two panes side by side where a screen has two parts, for windows 600 dp wide or wider, such
     * as the Fold8's inner screen or its cover screen turned sideways.
     */
    TWO_PANE,
}

/** The widest a column of text and controls gets, so lines stay easy to read on wide windows. */
val MaxContentWidth: Dp = 600.dp

/**
 * The pane layout for the current window, from Material 3 adaptive window size classes. It changes
 * when the window does, for example when the phone is folded or unfolded.
 */
@Composable
fun currentPaneLayout(): PaneLayout = currentWindowAdaptiveInfoV2().windowSizeClass.paneLayout()

/** Compact width (under 600 dp) gets one pane; medium width and wider get two. */
internal fun WindowSizeClass.paneLayout(): PaneLayout =
    if (isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)) PaneLayout.TWO_PANE else PaneLayout.ONE_PANE
