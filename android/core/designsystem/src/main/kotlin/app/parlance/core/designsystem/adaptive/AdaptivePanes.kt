package app.parlance.core.designsystem.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A screen's two parts, laid out for the window: one scrolling column for [PaneLayout.ONE_PANE],
 * or two panes side by side, each scrolling on its own, for [PaneLayout.TWO_PANE]. Give it a
 * bounded height, for example `Modifier.weight(1f)` inside a column.
 *
 * Both parts keep their place in the composition when the layout switches, so folding or
 * unfolding the phone keeps everything in them: typed text, focus, and anything expanded.
 *
 * @param first the column's top part, or the pane at the start (left, in left-to-right languages).
 * @param second the part below it in one column, or the pane at the end.
 * @param onePaneModifier added to the single column, in one-pane layouts only.
 * @param firstPaneModifier added to the first pane, in two-pane layouts only.
 * @param secondPaneModifier added to the second pane, in two-pane layouts only.
 * @param contentPadding space around the parts, inside the scrolling area.
 * @param spacing space between the two parts in one column.
 */
@Composable
fun AdaptivePanes(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    paneLayout: PaneLayout = currentPaneLayout(),
    onePaneModifier: Modifier = Modifier,
    firstPaneModifier: Modifier = Modifier,
    secondPaneModifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    spacing: Dp = 0.dp,
) {
    val twoPanes = paneLayout == PaneLayout.TWO_PANE
    // Each layout keeps its own scroll position, so switching back returns to where it was.
    val columnScroll = rememberScrollState()
    val firstPaneScroll = rememberScrollState()
    val secondPaneScroll = rememberScrollState()
    Layout(
        content = {
            // The same two boxes in both layouts; only their modifiers change.
            Box(if (twoPanes) firstPaneModifier.verticalScroll(firstPaneScroll).padding(contentPadding) else Modifier) {
                first()
            }
            Box(if (twoPanes) secondPaneModifier.verticalScroll(secondPaneScroll).padding(contentPadding) else Modifier) {
                second()
            }
        },
        modifier = if (twoPanes) {
            modifier
        } else {
            modifier.then(onePaneModifier).verticalScroll(columnScroll).padding(contentPadding)
        },
    ) { measurables, constraints ->
        val (firstPart, secondPart) = measurables
        if (twoPanes) {
            check(constraints.hasBoundedHeight) { "AdaptivePanes needs a bounded height to show two panes" }
            val firstWidth = constraints.maxWidth / 2
            val secondWidth = constraints.maxWidth - firstWidth
            val firstPane = firstPart.measure(Constraints.fixed(firstWidth, constraints.maxHeight))
            val secondPane = secondPart.measure(Constraints.fixed(secondWidth, constraints.maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) {
                firstPane.placeRelative(0, 0)
                secondPane.placeRelative(firstWidth, 0)
            }
        } else {
            val width = constraints.maxWidth
            val top = firstPart.measure(Constraints(minWidth = width, maxWidth = width))
            val bottom = secondPart.measure(Constraints(minWidth = width, maxWidth = width))
            // No gap below the first part while the second one is empty.
            val gap = if (bottom.height > 0) spacing.roundToPx() else 0
            layout(width, (top.height + gap + bottom.height).coerceIn(constraints.minHeight, constraints.maxHeight)) {
                top.placeRelative(0, 0)
                bottom.placeRelative(0, top.height + gap)
            }
        }
    }
}
