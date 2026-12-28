package app.parlance.feature.help

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.designsystem.theme.ParlanceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What's new at the Fold8's sizes: everything can be read, and every Show me goes somewhere. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WhatsNewScreenTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun cover() = readsAndOpensEverything()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sideways() = readsAndOpensEverything()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun inner() = readsAndOpensEverything()

    private fun readsAndOpensEverything() {
        val opened = mutableListOf<HelpTarget>()
        ui.setContent { ParlanceTheme { WhatsNewScreen(onBack = {}, onOpen = { opened += it }) } }
        WhatsNew.items.forEachIndexed { index, item ->
            ui.onNodeWithTag(WhatsNewTags.item(index)).performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(item.title).assertIsDisplayed()
            // Buttons' names stand out instead of being in quotes.
            ui.onNodeWithText(item.text.replace("\"", "")).assertExists()
            item.target?.let { ui.onNodeWithTag(WhatsNewTags.show(it)).performScrollTo().performClick() }
        }
        assertEquals(WhatsNew.items.mapNotNull { it.target }, opened)
    }
}
