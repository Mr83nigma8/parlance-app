package app.parlance.feature.dates

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.DateIdeaOutcome
import app.parlance.core.gateway.GeminiProblem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA. Everyone is invented, and Gemini is a fake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PersonalIdeasTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val world = DatesTestWorld()

    @After
    fun close() = world.close()

    @Test
    fun onlyTheChosenPersonsConfirmedDetailsAndTheBioGoWithTheNameHidden() {
        val robin = world.person("TEST Robin", "TEST climbing")
        world.person("TEST Sasha", "TEST chess")
        val model = world.start()
        model.start(DatesStart(robin, "TEST I hate loud bars"))
        settle { !model.loading }
        assertEquals("Opening it asks nothing", 0, world.asked.size)

        model.askGemini(model.wishes())
        settle { !model.thinking }

        val sent = world.asked.single()
        assertEquals(listOf("TEST I hate loud bars", "TEST climbing"), sent.details.map { it.text })
        assertEquals(listOf("TEST Robin"), sent.names)
        assertTrue("cost at most: high" in sent.wishes)
        assertEquals("TEST Climb a wall", model.personal.single().title)

        model.askGemini(model.wishes())
        settle { !model.thinking }
        assertEquals(listOf("TEST Climb a wall"), world.asked.last().seen)

        // Someone else starts empty.
        model.choose(null)
        assertTrue(model.personal.isEmpty() && model.about.isEmpty())
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun aBioAloneIsEnoughAndAnIdeaCanBeSuggested() {
        val model = world.start()
        val suggested = mutableListOf<String>()
        compose.setContent { ParlanceTheme { DatesContent({}, model, onSuggest = { suggested += it }) } }
        compose.onNodeWithTag("dates_ask").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("dates_about").performScrollTo().performTextInput("TEST climber")
        compose.onNodeWithTag("dates_ask").performScrollTo().performClick()
        compose.waitUntil(10_000) { model.personal.isNotEmpty() }
        compose.onNodeWithTag("dates_personal_places_0").performScrollTo().assertExists()
        compose.onNodeWithTag("dates_suggest_0").performScrollTo().performClick()
        assertEquals(listOf("TEST Climb a wall"), suggested)

        world.answer = DateIdeaOutcome.Failed(GeminiProblem.NoConnection)
        compose.runOnIdle { model.askGemini(emptyList()) }
        compose.waitUntil(10_000) { model.problem != null }
        compose.onNodeWithText("There’s no internet connection.").performScrollTo().assertExists()
        assertFalse(model.thinking)
    }
}
