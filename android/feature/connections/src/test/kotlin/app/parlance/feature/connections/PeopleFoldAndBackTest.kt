package app.parlance.feature.connections

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.model.FactCategory
import app.parlance.feature.connections.TestPeople.QUILLARA
import app.parlance.feature.connections.TestPeople.TYPED_NOTE
import app.parlance.feature.connections.TestPeople.TYPED_SEARCH
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

/** TEST ONLY: the screen before People, as the welcome screen is in the app. */
@Serializable
internal data object HomeTestRoute : NavKey

/**
 * Folding and unfolding keep what's on screen (issue #28), and Back works as on the Fold8: from a
 * person's page to the list on the cover screen, and out of People once nothing inside is left.
 */
class PeopleFoldAndBackTest : PeopleTestBase() {

    @Test
    @Config(qualifiers = COVER)
    fun foldingAndUnfoldingKeepsTheOpenPersonTheSearchAndWhatIsTyped() {
        val quillara = people.quillara()
        people.quillaria()
        val layout = mutableStateOf(PaneLayout.ONE_PANE)
        showPeople(paneLayout = { layout.value })
        node(PeopleTags.SEARCH).performTextInput(TYPED_SEARCH)
        open(quillara)
        tap(PeopleTags.addDetail(FactCategory.NOTE))
        node(PeopleTags.DIALOG_FIELD).performTextInput(TYPED_NOTE)

        layout.value = PaneLayout.TWO_PANE // Unfold while typing.
        composeRule.waitForIdle()
        node(PeopleTags.DIALOG_FIELD).assert(hasText(TYPED_NOTE))

        layout.value = PaneLayout.ONE_PANE // Fold again.
        composeRule.waitForIdle()
        node(PeopleTags.DIALOG_FIELD).assert(hasText(TYPED_NOTE))

        layout.value = PaneLayout.TWO_PANE // Unfold, and stop typing.
        composeRule.waitForIdle()
        click(PeopleTags.DIALOG_CANCEL)
        node(PeopleTags.LIST_PANE).assertExists()
        node(PeopleTags.row(quillara)).assertIsSelected()
        node(PeopleTags.SEARCH).assert(hasText(TYPED_SEARCH))
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)

        layout.value = PaneLayout.ONE_PANE // Fold: the page alone.
        composeRule.waitForIdle()
        node(PeopleTags.LIST_PANE).assertDoesNotExist()
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)
        click(PeopleTags.BACK)
        node(PeopleTags.SEARCH).assert(hasText(TYPED_SEARCH))
        node(PeopleTags.row(quillara)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldingDuringALinkKeepsTheStepAndWhatIsTyped() {
        val quillara = people.quillara()
        val layout = mutableStateOf(PaneLayout.TWO_PANE)
        showPeople(paneLayout = { layout.value })
        open(quillara)
        tap(PeopleTags.LINK_START)
        node(PeopleTags.HANDLE_FIELD).performTextInput(TestPeople.TYPED_HANDLE)

        layout.value = PaneLayout.ONE_PANE // Fold.
        composeRule.waitForIdle()

        node(PeopleTags.HANDLE_FIELD).assert(hasText(TestPeople.TYPED_HANDLE))
        node(PeopleTags.FLOW).assertIsDisplayed()
    }

    /** People inside the app's kind of navigation, after a home screen, with Back from the system. */
    private fun showPeopleAfterHome() {
        composeRule.setContent {
            ParlanceTheme {
                val backStack = rememberNavBackStack(HomeTestRoute, PeopleRoute)
                NavDisplay(
                    backStack = backStack,
                    onBack = { backStack.removeLastOrNull() },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    entryProvider = { key ->
                        when (key) {
                            HomeTestRoute -> NavEntry(key) { Text("Home screen (test)") }
                            PeopleRoute -> NavEntry(key) {
                                val created = viewModel { PeopleViewModel(people.vault, createSavedStateHandle()) }
                                model = created
                                PeopleScreen(onBack = { backStack.removeLastOrNull() }, viewModel = created)
                            }
                            else -> error("Unknown route: $key")
                        }
                    },
                )
            }
        }
        waitFor { model.list !is ListState.Loading }
    }

    private fun pressBack() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = COVER)
    fun onTheCoverScreenBackGoesFromThePageToTheListAndThenLeavesPeople() {
        val quillara = people.quillara()
        showPeopleAfterHome()
        open(quillara)

        pressBack()
        node(PeopleTags.LIST_PANE).assertIsDisplayed()
        node(PeopleTags.PERSON_PAGE).assertDoesNotExist()
        composeRule.onNode(hasText("Home screen (test)")).assertDoesNotExist()

        pressBack()
        composeRule.onNode(hasText("Home screen (test)")).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = INNER)
    fun onTheInnerScreenBackClosesAStepThenLeavesPeople() {
        val quillara = people.quillara()
        showPeopleAfterHome()
        open(quillara)
        tap(PeopleTags.LINK_START)
        waitForTag(PeopleTags.HANDLE_FIELD)

        pressBack()
        node(PeopleTags.FLOW).assertDoesNotExist()
        assertEquals(quillara, model.selectedId)
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)

        // The list and the page show together, so Back leaves People.
        pressBack()
        composeRule.onNode(hasText("Home screen (test)")).assertIsDisplayed()
    }
}
