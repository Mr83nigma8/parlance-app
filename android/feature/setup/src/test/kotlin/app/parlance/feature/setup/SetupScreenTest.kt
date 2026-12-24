package app.parlance.feature.setup

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.designsystem.theme.ParlanceTheme
import androidx.compose.runtime.*
import app.parlance.core.onboarding.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. No personal content or live services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SetupScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun cover() = exercise(false)

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sideways() = exercise(true)

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun unfolded() = exercise(true)

    private fun exercise(wide: Boolean) {
        val before = DeviceCapabilities(canDrawOverlays = true, keyboardEnabled = true, isSideloaded = true)
        var live by mutableStateOf(Readiness(before, false))
        var prefs by mutableStateOf(OnboardingPrefs())
        var destination: StepRequirement? = null
        var opened = false
        compose.setContent {
            ParlanceTheme {
                SetupContent(live, prefs, false, {
                    prefs = if (it in prefs.skippedSteps) prefs.resume(it) else prefs.skip(it)
                }, {}, { opened = true }, { destination = it })
            }
        }
        compose.onNodeWithTag(if (wide) "detail" else "single").assertIsDisplayed()
        compose.onNodeWithText("Allow Parlance to appear on top.").assertDoesNotExist()
        compose.onNodeWithText("Turn on Parlance in Accessibility.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open Accessibility").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(StepRequirement.ENABLE_ACCESSIBILITY, destination)
        compose.onNodeWithTag("toggle_ASSIST_BUBBLE").performScrollTo().performClick()
        compose.onNodeWithText("Skipped").assertExists()
        compose.onNodeWithText("Resume").performScrollTo().performClick()
        compose.onNodeWithText("Skipped").assertDoesNotExist()
        compose.onNodeWithText("Notification settings").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(opened)
        compose.runOnIdle { live = Readiness(before.copy(accessibilityEnabled = true), true) }
        compose.onNodeWithText("Turn on Parlance in Accessibility.").assertDoesNotExist()
        compose.onNodeWithText("Notifications allowed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open People").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(StepRequirement.ADD_FIRST_PERSON, destination)
    }

    @Test
    fun unavailableKeyAndVaultAreIndependentOfOtherSteps() = kotlinx.coroutines.runBlocking {
        val status = object : SetupStatus {
            override suspend fun hasGeminiKey(): Boolean = throw SecurityException()
            override suspend fun hasMainKeyboard() = true
            override suspend fun hasPerson(): Boolean = throw UnsatisfiedLinkError()
        }
        val result = readReadiness(compose.activity, status)
        assertTrue(result.capabilities.hasMainKeyboard)
        assertTrue(OnboardingStep.FIRST_PERSON in result.unavailable)
        assertTrue(OnboardingStep.GEMINI_KEY in result.unavailable)
    }
}
