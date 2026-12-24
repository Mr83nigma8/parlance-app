package app.parlance.feature.welcome

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.theme.ParlanceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** TEST DATA only. Exercise the real screen for every combination without opening external apps. */
@RunWith(RobolectricTestRunner::class)
// Android's real text measuring: without it nothing ever wraps, so nothing could be cut off.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37])
class LargeTextAccessibilityTest {
    @get:Rule val composeRule = createComposeRule()
    private var pixelsPerDp = 0f
    private lateinit var colors: ColorScheme
    private var variant = ""

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun cover() = exercise()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sideways() = exercise()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun inner() = exercise()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun distinguishesWrappingFromLostText() {
        val samples = listOf("TEST DATA wraps onto more lines", "TEST DATA cut short", "TEST DATA ellipsis")
        composeRule.setContent {
            ParlanceTheme {
                Column(Modifier.width(80.dp)) {
                    Text(samples[0])
                    Text(samples[1], maxLines = 1, overflow = TextOverflow.Clip)
                    Text(samples[2], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        for ((index, sample) in samples.withIndex()) {
            val node = composeRule.onNodeWithText(sample).fetchSemanticsNode()
            composeRule.runOnIdle {
                val layouts = mutableListOf<TextLayoutResult>()
                assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
                assertEquals(index > 0, clipped(layouts.single()))
            }
        }
    }

    private fun exercise() {
        var entered = 0
        val groups = listOf(
            "Chats" to listOf("Chat check", "Your style", "Things to talk about", "Keep in touch"),
            "Dates" to listOf("Dashboard", "Date ideas", "Plan finder", "Safe date"),
            "Your profile" to listOf("Photos", "Photo editor", "Camera", "Photo face-off", "Profile makeover", "What works"),
            "Parlance" to listOf("Setup", "Keyboard rules", "Backup", "Help"),
        )
        val sections = groups.map { (title, labels) ->
            HomeSection(title, labels.map { HomeLink(it) { entered++ } })
        }
        val links = listOf("Get reply ideas", "People") + groups.flatMap { it.second }
        var fontScale by mutableStateOf(1f)
        composeRule.setContent {
            val scale = fontScale
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                ParlanceTheme {
                    val scheme = MaterialTheme.colorScheme
                    SideEffect {
                        colors = scheme
                        pixelsPerDp = density
                    }
                    key(scale) {
                        WelcomeScreen(
                            appName = "Parlance", versionName = "TEST DATA",
                            onGetReplyIdeas = { entered++ }, onOpenPeople = { entered++ },
                            sections = sections,
                        )
                    }
                }
            }
        }
        for (scale in listOf(1f, 1.5f, 2f)) {
            variant = "scale=$scale"
            composeRule.runOnIdle { fontScale = scale }
            composeRule.waitForIdle()
            contrast()
            audit()
            val before = entered
            for (label in links) {
                composeRule.onNodeWithText(label).performScrollTo().performClick()
            }
            composeRule.runOnIdle { assertEquals(before + links.size, entered) }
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
