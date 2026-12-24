package app.parlance.feature.insights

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
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.feature.insights.di.InsightsClock
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. Exercise the real screen for every combination without opening external apps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class LargeTextAccessibilityTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()
    private var pixelsPerDp = 0f
    private lateinit var colors: ColorScheme
    private var variant = ""

    private lateinit var folder: File
    private var keystoreKey: SecretKey? = null
    private lateinit var viewModel: InsightsViewModel

    private val fixedClock = object : InsightsClock {
        override fun today(): LocalDate = LocalDate.of(2026, 12, 20)
    }

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("insights-screen-test").toFile()
        val store = EncryptedInsightsStore(
            folder = { folder },
            wrapper = AesGcmKeyWrapper(
                purpose = INSIGHTS_KEY_PURPOSE,
                keyForWrapping = {
                    keystoreKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                        .also { keystoreKey = it }
                },
                keyForUnwrapping = { keystoreKey },
            ),
            deleteKey = { keystoreKey = null },
            io = Dispatchers.Unconfined,
        )
        viewModel = InsightsViewModel(store, fixedClock)
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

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
                        InsightsContent(onBack = {}, viewModel = viewModel)
                    }
                }
            }
        }
        for (scale in listOf(1f, 1.5f, 2f)) {
            for (dark in listOf(false, true)) {
                variant = "scale=$scale dark=$dark"
                composeRule.runOnIdle { mode = scale to dark }
                composeRule.waitForIdle()
                contrast()
                audit()
                fun control(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                val first = viewModel.versions.isEmpty()
                control(if (first) InsightsTags.EMPTY_ADD_BUTTON else InsightsTags.ADD_VERSION_BUTTON).performClick()
                audit()
                val name = control(InsightsTags.VERSION_NAME_INPUT)
                name.performTextReplacement("TEST DATA")
                name.assertTextContains("TEST DATA")
                if (first) {
                    control(InsightsTags.periodStartInput(0)).assertIsEnabled()
                    control(InsightsTags.periodEndInput(0)).assertIsEnabled()
                    control(InsightsTags.periodSourceChip(0, StoredProvenance.ACTUAL)).performClick()
                    control(InsightsTags.VERSION_SAVE).performClick()
                } else {
                    control(InsightsTags.VERSION_CANCEL).performClick()
                }
                composeRule.waitForIdle()
                control(InsightsTags.versionAddResultsButton(viewModel.versions.single().id)).performClick()
                audit()
                control(InsightsTags.resultMetricInput(StoredMetric.MESSAGES_SENT)).performTextReplacement("12")
                control(InsightsTags.RESULT_CANCEL).performClick()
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
