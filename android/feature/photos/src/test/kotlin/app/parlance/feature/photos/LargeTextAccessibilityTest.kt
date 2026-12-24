package app.parlance.feature.photos

import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertAny
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import app.parlance.core.designsystem.theme.ParlanceTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. Exercise the real screen for every combination without opening external apps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class LargeTextAccessibilityTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()
    private var pixelsPerDp = 0f
    private lateinit var colors: ColorScheme
    private var variant = ""

    private lateinit var world: PhotosTestWorld
    @After fun close() { world.folder.deleteRecursively() }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun cover() = exercise()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sideways() = exercise()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun inner() = exercise()

    private fun exercise() {
        world = PhotosTestWorld()
        val model = world.viewModel()
        var mode by mutableStateOf(1f to false)
        composeRule.setContent {
            val (scale, dark) = mode
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                ParlanceTheme(darkTheme = dark) {
                    val scheme = MaterialTheme.colorScheme
                    SideEffect {
                        colors = scheme
                        pixelsPerDp = density
                    }
                    key(scale, dark) {
                        PhotosScreen(onBack = {}, onOpenSettings = {}, viewModel = model)
                    }
                }
            }
        }
        for (scale in listOf(1f, 1.5f, 2f)) {
            for (dark in listOf(false, true)) {
                variant = "scale=$scale dark=$dark"
                composeRule.runOnIdle { mode = scale to dark }
                composeRule.waitForIdle()
                if (model.data.library.ids.isEmpty()) {
                    composeRule.runOnIdle { model.add(EVERYDAY, listOf(world.photo(1))) }
                    composeRule.waitForIdle()
                    assertEquals(1, model.data.library.ids.size)
                }
                contrast()
                audit()
                val grid = composeRule.onNodeWithTag(PhotosTags.GRID)
                fun reach(tag: String): SemanticsNodeInteraction {
                    grid.performScrollToNode(hasTestTag(tag))
                    val target = composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                    inspect(target)
                    return target
                }
                val library = model.data.library
                for ((index, category) in library.categories.withIndex()) {
                    if (library.roomIn(category) > 0) reach(PhotosTags.addTo(index))
                    if (category == EVERYDAY) {
                        reach(PhotosTags.photo(index, 0)).performClick()
                        audit()
                        composeRule.onNodeWithTag(PhotosTags.DETAIL_CLOSE).performScrollTo().performClick()
                    }
                }
                reach(PhotosTags.NEW_CATEGORY)
                for (tab in listOf(PhotosTab.CHECK, PhotosTab.RATINGS, PhotosTab.LINEUP, PhotosTab.LIBRARY)) {
                    composeRule.onNodeWithTag(PhotosTags.tab(tab)).performScrollTo().performClick()
                    composeRule.waitForIdle()
                    audit()
                    when (tab) {
                        PhotosTab.CHECK -> reach(PhotosTags.CHOOSE_TO_CHECK)
                        PhotosTab.RATINGS -> {
                            reach(PhotosTags.rate(0)).performClick().assertIsOn()
                            reach(PhotosTags.RATE).assertIsEnabled()
                            reach(PhotosTags.rate(0)).performClick().assertIsOff()
                        }
                        PhotosTab.LINEUP -> reach(PhotosTags.SAVE_LINEUP)
                        PhotosTab.LIBRARY -> reach(PhotosTags.NEW_CATEGORY)
                    }
                }
            }
        }
    }

    // Use merged semantics for TalkBack controls and the original nodes for text layout.
    private fun audit() {
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        composeRule.onAllNodes(heading, useUnmergedTree = true).assertAny(hasTextLabel)
        val controls = composeRule.onAllNodes(hasClickAction() or hasSetTextAction()).fetchSemanticsNodes()
        assertTrue(variant, controls.isNotEmpty())
        for (node in controls) {
            val target = composeRule.onNode(SemanticsMatcher("control " + node.id) { it.id == node.id })
            if (generateSequence(node.parent) { it.parent }.any { SemanticsActions.ScrollBy in it.config }) {
                target.performScrollTo()
            }
            inspect(target)
        }
        val labels = composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true,
        ).fetchSemanticsNodes()
        composeRule.runOnIdle {
            for (label in labels) {
                // Editable text can scroll within its field. Static copy and action labels must fit.
                if (SemanticsProperties.EditableText in label.config) continue
                val layouts = mutableListOf<TextLayoutResult>()
                val read = label.config[SemanticsActions.GetTextLayoutResult].action ?: continue
                if (!read(layouts)) continue
                for (layout in layouts) {
                    val last = layout.lineCount - 1
                    val end = if (last < 0) 0 else layout.getLineEnd(last)
                    val length = layout.layoutInput.text.text.trimEnd().length
                    val detail = "$variant node ${label.id}, size ${layout.size}, lines ${layout.lineCount}, end $end/$length"
                    assertFalse("Clipped label, $detail", clipped(layout))
                }
            }
        }
    }

    // Semantics reconstructs a paragraph. Its intrinsic size can exceed the rounded
    // layout size even when every line fits. Test for missing content instead.
    private fun clipped(layout: TextLayoutResult): Boolean {
        val input = layout.layoutInput
        val last = layout.lineCount - 1
        if (last < 0) return input.text.isNotBlank()
        if (layout.getLineEnd(last) < input.text.text.trimEnd().length) return true
        if ((0..last).any(layout::isLineEllipsized)) return true
        val bounds = input.constraints
        if (bounds.hasBoundedHeight && layout.getLineBottom(last) > bounds.maxHeight + 1f) return true
        return bounds.hasBoundedWidth && (0..last).any { line ->
            layout.getLineRight(line) - layout.getLineLeft(line) > bounds.maxWidth + 1f
        }
    }

    private val hasTextLabel = SemanticsMatcher("heading with text") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.isNotBlank() }
    }

    private fun inspect(target: SemanticsNodeInteraction) {
        val initial = target.assertIsDisplayed().fetchSemanticsNode()
        // ScrollTo may leave part of a chip's expanded touch area outside the viewport.
        // Bring the whole target into view before measuring its actual hit box.
        val hit = initial.touchBoundsInRoot
        val node = if (minOf(hit.width, hit.height) + 0.5f < 48f * pixelsPerDp) {
            val pane = generateSequence(initial.parent) { it.parent }.firstOrNull { SemanticsActions.ScrollBy in it.config }
            if (pane != null) {
                composeRule.runOnIdle {
                    val offset = initial.boundsInRoot.center - pane.boundsInRoot.center
                    pane.config[SemanticsActions.ScrollBy].action?.invoke(offset.x, offset.y)
                }
            }
            target.assertIsDisplayed().fetchSemanticsNode()
        } else initial
        val box = node.touchBoundsInRoot
        val where = "$variant, node " + node.id + " " + node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
        assertTrue("Touch width " + box.width / pixelsPerDp + " dp, " + where, box.width + 0.5f >= 48f * pixelsPerDp)
        assertTrue("Touch height " + box.height / pixelsPerDp + " dp, " + where, box.height + 0.5f >= 48f * pixelsPerDp)
        val config = node.config
        if (SemanticsProperties.Disabled !in config) {
            assertTrue("No action, " + where, config.getOrNull(SemanticsActions.OnClick)?.action != null ||
                config.getOrNull(SemanticsActions.SetText)?.action != null)
        }
        if (config.getOrNull(SemanticsProperties.Role) == Role.Button &&
            config.getOrNull(SemanticsProperties.Text).orEmpty().none { it.isNotBlank() }
        ) {
            assertTrue("Unnamed icon button, " + where,
                config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.isNotBlank() })
        }
    }

    private fun contrast() {
        with(colors) {
            for ((ink, paper) in listOf(
                onSurface to surface, onSurfaceVariant to surface, onSurfaceVariant to surfaceContainer,
                onSurface to surfaceContainerHighest, onSurfaceVariant to surfaceContainerHighest,
                primary to surface, onPrimary to primary, onPrimaryContainer to primaryContainer,
                primary to surfaceContainerHighest, onSurface to surfaceContainer, onSurface to surfaceVariant,
                onSecondaryContainer to secondaryContainer, error to surface, onErrorContainer to errorContainer,
                onTertiaryContainer to tertiaryContainer, onBackground to background, onError to error,
            )) {
                val a = ink.luminance()
                val b = paper.luminance()
                val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
                assertTrue("Normal text contrast $ratio, $variant", ratio >= 4.5f)
            }
        }
    }
}
