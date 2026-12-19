package app.parlance.feature.connections

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.feature.connections.TestPeople.FICTIONAL_PHONE
import app.parlance.feature.connections.TestPeople.HINGE
import app.parlance.feature.connections.TestPeople.ODRAN
import app.parlance.feature.connections.TestPeople.QUILLARA
import app.parlance.feature.connections.TestPeople.QUILLARA_HANDLE
import app.parlance.feature.connections.TestPeople.QUILLARA_NICKNAME
import app.parlance.feature.connections.TestPeople.QUILLARIA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The People list: empty, adding someone, what each row shows, order and search, at the Fold8's sizes. */
class PeopleListTest : PeopleTestBase() {

    @Test
    @Config(qualifiers = COVER)
    fun anEmptyVaultExplainsWhatItIsForOnTheCoverScreen() {
        showPeople()

        node(PeopleTags.EMPTY).assertIsDisplayed()
        text("No one here yet").assertIsDisplayed()
        composeRule.onNodeWithText("X Vault keeps what you know about each person you talk to", substring = true).assertIsDisplayed()
        node(PeopleTags.ADD_PERSON).performScrollTo().assertIsDisplayed()
        node(PeopleTags.SEARCH).assertDoesNotExist()
        node(PeopleTags.DETAIL_PANE).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = INNER)
    fun anEmptyVaultOnTheInnerScreenShowsTheExplanationBesideThePagesPlace() {
        showPeople()

        node(PeopleTags.EMPTY).assertIsDisplayed()
        node(PeopleTags.PLACEHOLDER).assertIsDisplayed()
        assertListBesideThePage()
    }

    @Test
    @Config(qualifiers = COVER)
    fun addingAPersonOpensTheirPageAloneOnTheCoverScreenAndBackReturnsToTheList() {
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        node(PeopleTags.DIALOG_CONFIRM).assertIsNotEnabled()
        node(PeopleTags.DIALOG_FIELD).performTextInput(QUILLARA)
        click(PeopleTags.DIALOG_CONFIRM)
        waitFor { model.selectedId != null }
        val id = model.selectedId!!
        waitForPage(id)

        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)
        node(PeopleTags.LIST_PANE).assertDoesNotExist()
        assertEquals(listOf(QUILLARA), people.everyone().map { it.displayName })

        click(PeopleTags.BACK)
        node(PeopleTags.LIST_PANE).assertIsDisplayed()
        node(PeopleTags.row(id)).assert(hasText(QUILLARA))
        node(PeopleTags.PERSON_PAGE).assertDoesNotExist()
        assertEquals("Back from the page should stay in People", 0, leftPeople)

        click(PeopleTags.BACK)
        assertEquals(1, leftPeople)
    }

    @Test
    @Config(qualifiers = INNER)
    fun addingAPersonShowsTheListAndTheirPageSideBySideOnTheInnerScreen() {
        val odran = people.person(ODRAN)
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        node(PeopleTags.DIALOG_FIELD).performTextInput(QUILLARA)
        click(PeopleTags.DIALOG_CONFIRM)
        waitFor { model.selectedId != null && model.selectedId != odran }
        val id = model.selectedId!!
        waitForPage(id)

        assertListBesideThePage()
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)
        waitForTag(PeopleTags.row(id))
        node(PeopleTags.row(id)).assertIsSelected()
        node(PeopleTags.row(odran)).assertIsDisplayed()
        // Both panes are already on screen, so Back leaves People.
        click(PeopleTags.BACK)
        assertEquals(1, leftPeople)
    }

    @Test
    @Config(qualifiers = INNER_SIDEWAYS)
    fun theInnerScreenTurnedSidewaysAlsoShowsBothPanes() {
        val quillara = people.quillara()
        showPeople()
        open(quillara)

        assertListBesideThePage()
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)
    }

    @Test
    @Config(qualifiers = COVER)
    fun theSameNameIsAllowedWithAWarningButASimilarNameIsNot() {
        people.person(QUILLARA)
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        node(PeopleTags.DIALOG_FIELD).performTextInput(QUILLARA.uppercase())
        composeRule.onNodeWithText("You already have someone with this name", substring = true).assertIsDisplayed()
        node(PeopleTags.DIALOG_FIELD).performTextReplacement(QUILLARIA)
        composeRule.onNodeWithText("You already have someone with this name", substring = true).assertDoesNotExist()
        click(PeopleTags.DIALOG_CONFIRM)

        waitFor { model.peopleCount == 2 }
        assertEquals(setOf(QUILLARA, QUILLARIA), people.everyone().map { it.displayName }.toSet())
    }

    @Test
    @Config(qualifiers = COVER)
    fun eachRowShowsTheNameTheConfirmedNicknameTheAppsAndTheLastUpdate() {
        val quillara = people.person(QUILLARA) {
            facts.add(FactCategory.NICKNAME, QUILLARA_NICKNAME, Provenance.USER_ENTERED)
            // A suggested nickname isn't confirmed, so it isn't shown.
            facts.add(FactCategory.NICKNAME, "Suggested nickname", Provenance.INFERRED)
        }
        people.link(quillara, HINGE, QUILLARA_HANDLE)
        people.link(quillara, Channel.SMS, FICTIONAL_PHONE)
        val odran = people.person(ODRAN)
        showPeople()

        node(PeopleTags.row(quillara))
            .assert(hasText(QUILLARA))
            .assert(hasText("“$QUILLARA_NICKNAME” · Hinge, Text messages"))
            .assert(hasText("Updated ", substring = true))
        node(PeopleTags.row(odran)).assert(hasText(ODRAN)).assert(hasText("Updated ", substring = true))
        composeRule.onNodeWithText("Suggested nickname", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun theMostRecentlyUpdatedPersonComesFirst() {
        val quillara = people.person(QUILLARA)
        val odran = people.person(ODRAN)
        // Quillara changes last, so she comes first.
        people.link(quillara, HINGE, QUILLARA_HANDLE)
        showPeople()

        val first = node(PeopleTags.row(quillara)).getBoundsInRoot()
        val second = node(PeopleTags.row(odran)).getBoundsInRoot()
        assertTrue("Quillara was updated last, so she should be above Odran", first.bottom <= second.top)
    }

    @Test
    @Config(qualifiers = INNER)
    fun searchFindsPeopleByNameNicknameOrHandle() {
        val quillara = people.person(QUILLARA) {
            facts.add(FactCategory.NICKNAME, QUILLARA_NICKNAME, Provenance.USER_ENTERED)
        }
        people.link(quillara, HINGE, QUILLARA_HANDLE)
        val odran = people.person(ODRAN)
        people.link(odran, Channel.SMS, FICTIONAL_PHONE)
        showPeople()

        fun search(text: String, shown: Set<ConnectionId>) {
            node(PeopleTags.SEARCH).performTextReplacement(text)
            composeRule.waitForIdle()
            listOf(quillara, odran).forEach { id ->
                val rows = composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag(PeopleTags.row(id))).fetchSemanticsNodes()
                assertEquals("Searching “$text”", id in shown, rows.isNotEmpty())
            }
        }

        search("velisk", setOf(odran)) // A name, in lowercase.
        search(QUILLARA_NICKNAME.lowercase(), setOf(quillara)) // A confirmed nickname.
        search("@quillara.z", setOf(quillara)) // A handle, with its @.
        search("quillara.z", setOf(quillara)) // A handle without it: the name has a space there.
        search("555-0100", setOf(odran)) // A phone number, by its digits.
        search("zentrevo velisk", emptySet())
        node(PeopleTags.NO_MATCH).assertIsDisplayed()
        search("", setOf(quillara, odran))
    }
}
