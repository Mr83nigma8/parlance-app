package app.parlance.feature.connections

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import app.parlance.feature.connections.TestPeople.QUILLARA
import app.parlance.feature.connections.TestPeople.QUILLARA_HANDLE
import app.parlance.feature.connections.TestPeople.QUILLARA_HOBBY
import app.parlance.feature.connections.TestPeople.QUILLARA_IMPORTED_INTEREST
import app.parlance.feature.connections.TestPeople.QUILLARA_NICKNAME
import app.parlance.feature.connections.TestPeople.QUILLARA_SUGGESTED_FOOD
import app.parlance.feature.connections.TestPeople.QUILLARIA
import app.parlance.feature.connections.TestPeople.QUILLARIA_DATE_IDEA
import app.parlance.feature.connections.TestPeople.QUILLARIA_HANDLE
import app.parlance.feature.connections.TestPeople.QUILLARIA_NOTE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * Wrong-person protection on screen (spec §10): two people with nearly the same name stay apart,
 * and nothing about one of them ever shows on the other's page.
 */
class WrongPersonScreenTest : PeopleTestBase() {

    private val quillaraTexts = listOf(QUILLARA_NICKNAME, QUILLARA_HOBBY, QUILLARA_SUGGESTED_FOOD, QUILLARA_IMPORTED_INTEREST, QUILLARA_HANDLE)
    private val quillariaTexts = listOf(QUILLARIA_NOTE, QUILLARIA_DATE_IDEA, QUILLARIA_HANDLE)

    @Test
    @Config(qualifiers = INNER)
    fun peopleWithNearlyTheSameNameEachShowOnlyTheirOwnPage() {
        val quillara = people.quillara()
        val quillaria = people.quillaria()
        showPeople()
        // Each row pairs the right name with the right username, and never the other person's.
        node(PeopleTags.row(quillara))
            .assert(hasText("$QUILLARA ($QUILLARA_HANDLE · Hinge)"))
            .assert(!hasText(QUILLARIA_HANDLE, substring = true))
        node(PeopleTags.row(quillaria))
            .assert(hasText("$QUILLARIA ($QUILLARIA_HANDLE · Hinge)"))
            .assert(!hasText(QUILLARA_HANDLE, substring = true))

        open(quillara)
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)
        quillaraTexts.forEach { assertInsidePage(it) }
        quillariaTexts.forEach { assertNotOnPage(it) }

        open(quillaria)
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARIA)
        quillariaTexts.forEach { assertInsidePage(it) }
        quillaraTexts.forEach { assertNotOnPage(it) }
        assertNotOnPage(QUILLARA)
    }

    @Test
    @Config(qualifiers = INNER)
    fun anAnswerForThePersonWhoWasOpenBeforeNeverShows() {
        val quillara = people.quillara()
        val quillaria = people.quillaria()
        val gated = GatedVault(people.vault)
        showPeople(vault = gated)

        // Quillara's page is slow to load; the owner opens Quillaria before it arrives.
        gated.hold(quillara)
        tap(PeopleTags.row(quillara))
        tap(PeopleTags.row(quillaria))
        waitForPage(quillaria)
        gated.release(quillara)
        composeRule.waitForIdle()
        waitUntilSettled()

        assertEquals(quillaria, model.selectedId)
        assertEquals(quillaria, (model.page as PageState.Ready).page.id)
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARIA)
        quillaraTexts.forEach { assertNotOnPage(it) }
        assertNotOnPage(QUILLARA)
    }

    @Test
    @Config(qualifiers = COVER)
    fun openingSomeoneElseClosesTheStepsAndDialogsOfThePersonBefore() {
        val quillara = people.quillara()
        val quillaria = people.quillaria()
        showPeople()
        open(quillara)

        composeRule.runOnUiThread { model.onStartLink() }
        waitForTag(PeopleTags.HANDLE_FIELD)
        composeRule.runOnUiThread { model.onSelect(quillaria) }
        waitForPage(quillaria)
        assertNull("Quillara's link step should close", model.flow)

        composeRule.runOnUiThread { model.onRename() }
        waitForTag(PeopleTags.DIALOG_FIELD)
        composeRule.runOnUiThread { model.onSelect(quillara) }
        waitForPage(quillara)
        assertNull("Quillaria's Edit name step should close", model.flow)
        node(PeopleTags.DIALOG_FIELD).assertDoesNotExist()

        composeRule.runOnUiThread { model.onDeletePerson() }
        waitForTag(PeopleTags.DIALOG_CONFIRM)
        composeRule.runOnUiThread { model.onSelect(quillaria) }
        waitForPage(quillaria)
        assertNull("The question about deleting Quillara should close", model.dialog)
        node(PeopleTags.DIALOG_CONFIRM).assertDoesNotExist()
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARIA)
    }

    private fun assertInsidePage(text: String) = waitForOnPage(text, substring = true)
}
