package app.parlance.feature.connections

import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Add from a screen recording on a person's page (issue #118). TEST DATA: invented people. */
class RecordingFromPersonTest : PeopleTestBase() {

    private val opened = mutableListOf<ConnectionId>()

    private fun showWithRecording() {
        composeRule.setContent {
            ParlanceTheme {
                val created = viewModel { PeopleViewModel(people.vault, createSavedStateHandle()) }
                model = created
                PeopleScreen(onBack = {}, onAddRecording = { opened += it }, viewModel = created)
            }
        }
        waitFor { model.list !is ListState.Loading }
    }

    @Test
    fun itOpensForTheOpenPersonAndShowsWhatWasAddedOnTheWayBack() {
        val id = people.quillara()
        people.quillaria()
        showWithRecording()
        open(id)

        tap(PeopleTags.ADD_RECORDING)
        assertEquals(listOf(id), opened)

        runBlocking { people.vault.withConnection(id) { it.facts.add(FactCategory.HOBBY, "Flying kites", Provenance.USER_ENTERED) } }
        composeRule.runOnUiThread { model.onScreenResumed() }
        waitForOnPage("Flying kites")
    }
}
