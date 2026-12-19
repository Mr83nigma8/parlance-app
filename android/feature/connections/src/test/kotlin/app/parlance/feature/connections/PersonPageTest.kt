package app.parlance.feature.connections

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.feature.connections.TestPeople.HINGE
import app.parlance.feature.connections.TestPeople.ODRAN
import app.parlance.feature.connections.TestPeople.QUILLARA
import app.parlance.feature.connections.TestPeople.QUILLARA_HANDLE
import app.parlance.feature.connections.TestPeople.QUILLARA_HOBBY
import app.parlance.feature.connections.TestPeople.QUILLARA_IMPORTED_INTEREST
import app.parlance.feature.connections.TestPeople.QUILLARA_NICKNAME
import app.parlance.feature.connections.TestPeople.QUILLARA_SUGGESTED_FOOD
import app.parlance.feature.connections.TestPeople.QUILLARIA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** A person's page: what it shows, confirming suggestions, editing, and deleting, at the Fold8's sizes. */
class PersonPageTest : PeopleTestBase() {

    @Test
    @Config(qualifiers = COVER)
    fun thePageShowsEachDetailWithWhereItCameFromAndWhetherItIsConfirmed() {
        val quillara = people.quillara()
        showPeople()
        open(quillara)

        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)
        text("$QUILLARA_HANDLE · Hinge").performScrollTo().assertIsDisplayed()
        mapOf(
            FactCategory.NICKNAME to "Nickname",
            FactCategory.FAVORITE_FOOD to "Favorite foods",
            FactCategory.INTEREST to "Interests",
            FactCategory.HOBBY to "Hobbies",
        ).forEach { (category, title) ->
            node(PeopleTags.section(category)).performScrollTo().assertIsDisplayed()
            assertInside(PeopleTags.section(category), title)
        }
        // Kinds with nothing in them have no section, only a choice under Add a detail.
        node(PeopleTags.section(FactCategory.NOTE)).assertDoesNotExist()
        val expected = mapOf(
            QUILLARA_NICKNAME to "Entered by you · Confirmed",
            QUILLARA_HOBBY to "Entered by you · Confirmed",
            QUILLARA_SUGGESTED_FOOD to "Suggested · Not confirmed",
            QUILLARA_IMPORTED_INTEREST to "Imported · Not confirmed",
        )
        expected.forEach { (detail, label) ->
            val fact = people.fact(quillara, detail)
            node(PeopleTags.detail(fact.id)).performScrollTo().assertIsDisplayed()
            assertInside(PeopleTags.detail(fact.id), detail)
            assertInside(PeopleTags.detail(fact.id), label)
            val confirm = composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag(PeopleTags.confirmDetail(fact.id)))
            confirm.assertCountEquals(if (fact.confirmed) 0 else 1)
        }
        // A birthday can be added; one-only kinds stay on offer until they have a detail.
        node(PeopleTags.addDetail(FactCategory.BIRTHDAY)).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = INNER)
    fun confirmingASuggestionMarksItConfirmedAndNothingElseChanges() {
        val quillara = people.quillara()
        showPeople()
        open(quillara)
        val food = people.fact(quillara, QUILLARA_SUGGESTED_FOOD)

        tap(PeopleTags.confirmDetail(food.id))
        waitFor { people.fact(quillara, QUILLARA_SUGGESTED_FOOD).confirmed }
        waitUntilSettled()
        waitForNoTag(PeopleTags.confirmDetail(food.id))

        assertInside(PeopleTags.detail(food.id), "Suggested · Confirmed")
        val confirmed = people.fact(quillara, QUILLARA_SUGGESTED_FOOD)
        assertEquals("Confirming keeps where it came from", Provenance.INFERRED, confirmed.provenance)
        assertFalse("The import is still unconfirmed", people.fact(quillara, QUILLARA_IMPORTED_INTEREST).confirmed)
    }

    @Test
    @Config(qualifiers = COVER)
    fun theNameAndDetailsCanBeAddedEditedAndDeleted() {
        val quillara = people.person(QUILLARA)
        showPeople()
        open(quillara)

        tap(PeopleTags.EDIT_NAME)
        node(PeopleTags.DIALOG_FIELD).performTextReplacement(QUILLARIA)
        click(PeopleTags.DIALOG_CONFIRM)
        waitForDialogToClose()
        waitFor { (model.page as? PageState.Ready)?.page?.name == QUILLARIA }
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARIA)
        assertEquals(QUILLARIA, people.nameOf(quillara))

        tap(PeopleTags.addDetail(FactCategory.DATE_IDEA))
        node(PeopleTags.DIALOG_FIELD).performTextInput("Paper lantern workshop")
        click(PeopleTags.DIALOG_CONFIRM)
        waitForDialogToClose()
        waitForOnPage("Paper lantern workshop")
        val added = people.facts(quillara).single()
        assertEquals(FactCategory.DATE_IDEA, added.category)
        assertEquals(Provenance.USER_ENTERED, added.provenance)
        assertTrue("What the owner enters is confirmed", added.confirmed)
        assertInside(PeopleTags.section(FactCategory.DATE_IDEA), "Date ideas")

        tap(PeopleTags.editDetail(added.id))
        node(PeopleTags.DIALOG_FIELD).performTextReplacement("Paper lantern workshop by the river")
        click(PeopleTags.DIALOG_CONFIRM)
        waitForDialogToClose()
        waitForOnPage("Paper lantern workshop by the river")
        assertEquals(listOf("Paper lantern workshop by the river"), people.facts(quillara).map { it.text })

        tap(PeopleTags.deleteDetail(added.id))
        composeRule.onNodeWithText("“Paper lantern workshop by the river” will be deleted from this page", substring = true)
            .assertIsDisplayed()
        click(PeopleTags.DIALOG_CANCEL)
        assertEquals("Cancel keeps it", 1, people.facts(quillara).size)

        tap(PeopleTags.deleteDetail(added.id))
        click(PeopleTags.DIALOG_CONFIRM)
        waitForDialogToClose()
        waitForNoTag(PeopleTags.detail(added.id))
        assertEquals(emptyList<Fact>(), people.facts(quillara))
    }

    @Test
    @Config(qualifiers = INNER)
    fun editingASuggestionMakesItTheOwnersOwnConfirmedDetail() {
        val quillara = people.quillara()
        showPeople()
        open(quillara)
        val food = people.fact(quillara, QUILLARA_SUGGESTED_FOOD)

        tap(PeopleTags.editDetail(food.id))
        text("Saving your change marks it as entered by you.").assertIsDisplayed()
        node(PeopleTags.DIALOG_FIELD).performTextReplacement("Plum dumplings, not smoked")
        click(PeopleTags.DIALOG_CONFIRM)
        waitForDialogToClose()
        waitForOnPage("Plum dumplings, not smoked")
        waitForOnPage("Entered by you · Confirmed")

        val edited = people.facts(quillara).single { it.id == food.id }
        assertEquals(Provenance.USER_ENTERED, edited.provenance)
        assertTrue(edited.confirmed)
        assertInside(PeopleTags.detail(food.id), "Entered by you · Confirmed")
    }

    @Test
    @Config(qualifiers = COVER)
    fun deletingAPersonSaysWhatGoesAndDeletesThemFromTheVault() {
        val quillara = people.quillara()
        people.person(ODRAN)
        showPeople()
        open(quillara)

        tap(PeopleTags.DELETE_PERSON)
        text("Delete $QUILLARA?").assertIsDisplayed()
        composeRule.onNodeWithText("the name, 4 details, 1 linked username and 0 conversation records", substring = true)
            .assertIsDisplayed()
        click(PeopleTags.DIALOG_CANCEL)
        assertEquals("Cancel keeps them", 2, people.everyone().size)

        tap(PeopleTags.DELETE_PERSON)
        click(PeopleTags.DIALOG_CONFIRM)
        waitFor { model.selectedId == null && !model.busy }
        waitForTag(PeopleTags.NOTICE)

        text("Deleted. Nothing about them is left in X Vault.").assertIsDisplayed()
        assertEquals(listOf(ODRAN), people.everyone().map { it.displayName })
        assertNull("Their handle is free again", people.owner(HINGE, QUILLARA_HANDLE))
        waitForNoTag(PeopleTags.row(quillara))
        composeRule.onAllNodesWithText(QUILLARA, substring = true).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = INNER)
    fun deletingTheOpenPersonOnTheInnerScreenLeavesTheListAndAPlaceholder() {
        val quillara = people.quillara()
        val odran = people.person(ODRAN)
        showPeople()
        open(quillara)

        tap(PeopleTags.DELETE_PERSON)
        click(PeopleTags.DIALOG_CONFIRM)
        waitFor { model.selectedId == null && !model.busy }
        waitForNoTag(PeopleTags.row(quillara))

        node(PeopleTags.PLACEHOLDER).assertIsDisplayed()
        node(PeopleTags.row(odran)).assertIsDisplayed()
        assertEquals(listOf(odran), people.everyone().map { it.id })
    }
}
