package app.parlance.core.designsystem.header

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.parlance.core.designsystem.theme.ParlanceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. Verifies ScreenHeader across all three Fold8 screen sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ScreenHeaderTest {

    @get:Rule
    val compose = createComposeRule()

    @Test @Config(qualifiers = "w475dp-h751dp") fun cover() = exercise()
    @Test @Config(qualifiers = "w751dp-h475dp") fun sideways() = exercise()
    @Test @Config(qualifiers = "w739dp-h979dp") fun inner() = exercise()

    private fun exercise() {
        var backClicks = 0
        var actionClicks = 0
        val title = "Things to talk about with someone new"
        val subtitle = "Starting points you can put in your own words"
        compose.setContent {
            ParlanceTheme {
                ScreenHeader(
                    title = title,
                    subtitle = subtitle,
                    onBack = { backClicks++ },
                    backTag = "header_back_tag",
                    actions = {
                        TextButton(onClick = { actionClicks++ }) { Text("Action") }
                    },
                )
            }
        }

        compose.onNodeWithText(title).assertIsDisplayed().assert(isHeading())
        compose.onNodeWithText(subtitle).assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithTag("header_back_tag").performClick()
        compose.onNode(hasText("Action")).assertIsDisplayed().performClick()

        assertEquals(1, backClicks)
        assertEquals(1, actionClicks)
    }
}
