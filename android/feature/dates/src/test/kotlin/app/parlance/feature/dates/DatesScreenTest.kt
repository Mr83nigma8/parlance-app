package app.parlance.feature.dates

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.dates.Check
import app.parlance.core.dates.Diet
import app.parlance.core.dates.Interest
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.model.FactCategory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** TEST DATA only. Galaxy Z Fold8 sizes, with the real engine and a test-only unencrypted vault. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DatesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var world: DatesTestWorld
    private lateinit var model: DatesViewModel
    private var exits = 0

    @Before
    fun setUp() {
        world = DatesTestWorld()
    }

    @After
    fun close() = world.close()

    private fun show() {
        model = world.start()
        compose.setContent { ParlanceTheme { DatesContent(onBack = { exits++ }, model = model) } }
    }

    private fun text(label: String) = compose.onNodeWithText(label)

    private fun tap(label: String) {
        text(label).performScrollTo().assertIsDisplayed().performClick()
    }

    private fun choose() {
        tap("Choose from People")
        tap(NAME)
        settle { !model.loading && model.person != null }
        compose.waitForIdle()
    }

    private fun checkScreen(wide: Boolean) {
        val id = world.person(NAME, "Concerts")
        show()
        compose.onNodeWithTag("dates_choices").assertIsDisplayed()
        if (wide) compose.onNodeWithTag("dates_results").assertIsDisplayed()
        else compose.onNodeWithTag("dates_results").assertDoesNotExist()
        choose()
        text("Music").performScrollTo().assertIsSelected()
        text("Sports").assertIsNotSelected()
        text("Music · Hobby · Entered by you").performScrollTo().assertIsDisplayed()
        tap("Low")
        tap("Indoors")
        tap("Calm")
        tap("Morning")
        tap("60 min")
        tap("Vegetarian")
        tap("No alcohol")
        tap("Rain")
        compose.runOnIdle {
            assertEquals(setOf(Diet.VEGETARIAN, Diet.NO_ALCOHOL), model.choices.diets)
            assertEquals(setOf(Interest.MUSIC), model.choices.shared)
            assertEquals(60, model.choices.maxMinutes)
        }
        if (!wide) text("Show ideas").performClick()
        compose.onNodeWithTag("dates_results").assertIsDisplayed()
        if (!wide) compose.onNodeWithTag("dates_choices").assertDoesNotExist()
        text("Browse a record shop").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Matches a pick for Music", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("dates_save_0").performScrollTo().performClick()
        settle { !model.marking }
        tap("Saved")
        compose.onNodeWithTag("dates_plan_0").performScrollTo().performClick()
        text("Who would you love to hear live?").performScrollTo().assertIsDisplayed()
        for (item in listOf("Meet in public", "Tell a friend where you’ll be", "Plan your own way home",
            "Keep an eye on your drink", "Check opening hours")) {
            text(item).performScrollTo().assertIsDisplayed().assertIsOff().performClick()
            text(item).assertIsOn()
        }
        tap("Save to $NAME")
        settle { model.detail != DetailState.SAVING }
        text("Saved to $NAME").performScrollTo().assertIsDisplayed()
        assertEquals("Browse a record shop", world.facts(id).single { it.category == FactCategory.DATE_IDEA }.text)
        compose.onNodeWithContentDescription("Back").performClick()
        tap("Mark done")
        settle { !model.marking }
        tap("Done")
        text("Browse a record shop").performScrollTo().assertIsDisplayed()
        tap("Put back")
        settle { !model.marking }
        text("No ideas here yet.").performScrollTo().assertIsDisplayed()
        if (!wide) compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, exits)
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreen() = checkScreen(wide = false)

    @Test
    @Config(qualifiers = SIDEWAYS)
    fun coverSideways() = checkScreen(wide = true)

    @Test
    @Config(qualifiers = INNER)
    fun innerScreen() = checkScreen(wide = true)

    @Test
    @Config(qualifiers = COVER)
    fun worksWithoutAPersonAndRefreshChangesTheIdeas() {
        show()
        text("Show ideas").performClick()
        val original = model.ideas
        tap("Refresh")
        assertTrue(model.ideas.none { next -> original.any { it.idea == next.idea } })
        compose.onNodeWithTag("dates_plan_0").performScrollTo().performClick()
        text("Things to talk about").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save to ", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldKeepsThePersonChoicesAndChecklistWithoutSavingPersonalText() {
        val app = RuntimeEnvironment.getApplication()
        val pm = app.packageManager
        val host = pm.getActivityInfo(ComponentName(app, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        shadowOf(pm).addOrUpdateActivity(host)

        world.person(NAME, "Concerts")
        show()
        choose()
        tap("Books")
        text("Show ideas").performClick()
        compose.onNodeWithTag("dates_plan_0").performScrollTo().performClick()
        tap("Meet in public")
        val title = model.plan!!.idea.title
        for (size in listOf(INNER, COVER)) {
            RuntimeEnvironment.setQualifiers(size)
            compose.waitForIdle()
            text("Meet in public").performScrollTo().assertIsOn()
            text("For $NAME").performScrollTo().assertIsDisplayed()
            assertEquals(title, model.plan!!.idea.title)
            assertEquals(setOf(Check.MEET_IN_PUBLIC), model.checked)
            assertEquals(setOf(Interest.MUSIC, Interest.BOOKS), model.choices.shared)
        }

        val saved = Bundle()
        compose.runOnIdle {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(compose.activity, saved)
        }
        assertFalse(saved.isEmpty)
        val parcel = Parcel.obtain()
        parcel.writeBundle(saved)
        val bytes = parcel.marshall()
        parcel.recycle()
        for (privateText in listOf(NAME, "Concerts", title)) {
            for (encoding in listOf(Charsets.UTF_16LE, Charsets.UTF_8)) {
                val part = privateText.toByteArray(encoding)
                assertFalse((0..bytes.size - part.size).any { start -> part.indices.all { bytes[start + it] == part[it] } })
            }
        }
    }

    private companion object {
        const val COVER = "w475dp-h751dp"
        const val SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
        const val NAME = "Orla Testwell"
    }
}
