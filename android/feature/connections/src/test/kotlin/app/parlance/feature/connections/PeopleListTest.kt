package app.parlance.feature.connections

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.ListedApps
import app.parlance.core.model.Provenance
import app.parlance.feature.connections.TestPeople.FICTIONAL_PHONE
import app.parlance.feature.connections.TestPeople.HINGE
import app.parlance.feature.connections.TestPeople.ODRAN
import app.parlance.feature.connections.TestPeople.OTHER_CHANNEL
import app.parlance.feature.connections.TestPeople.OTHER_PLATFORM
import app.parlance.feature.connections.TestPeople.QUILLARA
import app.parlance.feature.connections.TestPeople.QUILLARA_HANDLE
import app.parlance.feature.connections.TestPeople.QUILLARA_NICKNAME
import app.parlance.feature.connections.TestPeople.QUILLARIA
import app.parlance.feature.connections.TestPeople.TYPED_REAL_NAME
import app.parlance.feature.connections.TestPeople.TYPED_USERNAME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * The People list: empty, adding someone (by real name, by username only, or both), what each
 * row shows, order and search, at the Fold8's sizes.
 */
class PeopleListTest : PeopleTestBase() {

    /** Opens Add person, types [name], and adds them. Returns the new person once their page is open. */
    private fun addByName(name: String): ConnectionId {
        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        node(PeopleTags.ADD_CONFIRM).performScrollTo().assertIsNotEnabled()
        node(PeopleTags.ADD_NAME).performScrollTo().performTextInput(name)
        tap(PeopleTags.ADD_CONFIRM)
        waitFor { model.adding == null && !model.busy && model.selectedId != null }
        val id = model.selectedId!!
        waitForPage(id)
        return id
    }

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

        val id = addByName(QUILLARA)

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

        val id = addByName(QUILLARA)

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
    @Config(qualifiers = COVER)
    fun someoneCanBeAddedWithOnlyAUsernameAndGetTheirRealNameLater() {
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        tap(PeopleTags.PLATFORM_OTHER)
        node(PeopleTags.OTHER_PLATFORM_FIELD).performScrollTo().performTextInput(OTHER_PLATFORM)
        node(PeopleTags.ADD_HANDLE).performScrollTo().performTextInput(TYPED_USERNAME)
        tap(PeopleTags.ADD_CONFIRM)

        // The username is linked only after the side-by-side check, like any other link.
        waitForTag(PeopleTags.CONFIRM_START)
        assertSideBySide()
        assertInside(PeopleTags.CONFIRM_END, TYPED_USERNAME)
        assertInside(PeopleTags.CONFIRM_END, OTHER_PLATFORM)
        val id = model.selectedId!!
        assertNull("Nothing is linked before Confirm", people.owner(OTHER_CHANNEL, TYPED_USERNAME))
        tap(PeopleTags.CONFIRM)
        waitFor { model.flow == null && !model.busy }
        waitForOnPage("$TYPED_USERNAME · $OTHER_PLATFORM")
        assertEquals(id, people.owner(OTHER_CHANNEL, TYPED_USERNAME))
        assertEquals(TYPED_USERNAME, people.nameOf(id))

        // Later the owner learns their real name.
        tap(PeopleTags.EDIT_NAME)
        node(PeopleTags.DIALOG_FIELD).performTextReplacement(TYPED_REAL_NAME)
        click(PeopleTags.DIALOG_CONFIRM)
        waitForDialogToClose()
        waitFor { (model.page as? PageState.Ready)?.page?.name == TYPED_REAL_NAME }
        click(PeopleTags.BACK)
        waitForTag(PeopleTags.row(id))

        node(PeopleTags.row(id)).assert(hasText("$TYPED_REAL_NAME ($TYPED_USERNAME · $OTHER_PLATFORM)"))
        node(PeopleTags.SEARCH).performTextReplacement("quokka")
        node(PeopleTags.row(id)).assertIsDisplayed()
        node(PeopleTags.SEARCH).performTextReplacement("ottoline")
        node(PeopleTags.row(id)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = INNER)
    fun aPersonAddedByUsernameOnlyShowsTheUsernameOnceWithItsApp() {
        val person = people.person(TYPED_USERNAME)
        people.link(person, OTHER_CHANNEL, TYPED_USERNAME)
        showPeople()

        node(PeopleTags.row(person)).assert(hasText("$TYPED_USERNAME ($OTHER_PLATFORM)"))
    }

    @Test
    @Config(qualifiers = INNER)
    fun aUsernameSomeoneAlreadyHasAddsNoOne() {
        people.quillara()
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        tap(PeopleTags.platform(HINGE.key))
        // The same username, typed without its @ and in capitals.
        node(PeopleTags.ADD_HANDLE).performScrollTo().performTextInput("QUILLARA.zentrevo")
        tap(PeopleTags.ADD_CONFIRM)
        waitForTag(PeopleTags.LINK_ERROR)

        node(PeopleTags.LINK_ERROR).assertTextEquals(
            "That username is already linked to someone in X Vault, so no one was added. Search the list for it to find them.",
        )
        assertEquals(1, people.everyone().size)
    }

    @Test
    @Config(qualifiers = COVER)
    fun whereHeKnowsThemFromIsKeptWithoutAUsername() {
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        composeRule.onNodeWithText("Where do you know them from?").performScrollTo().assertIsDisplayed()
        node(PeopleTags.ADD_NAME).performScrollTo().performTextInput(QUILLARA)
        tap(PeopleTags.platform(ListedApps.SDC.key))
        tap(PeopleTags.ADD_CONFIRM)

        waitForOnPage("Know them from SDC")
        val kept = people.facts(model.selectedId!!).single()
        assertTrue(kept.confirmed)
        assertEquals(FactCategory.NOTE, kept.category)
    }

    @Test
    @Config(qualifiers = INNER)
    fun sdcIsOnePlaceHoweverItWasSavedBefore() {
        val before = people.person(QUILLARA)
        people.link(before, Channel("sdc-com"), "velvet.quokka")
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        tap(PeopleTags.platform(ListedApps.SDC.key))
        node(PeopleTags.ADD_HANDLE).performScrollTo().performTextInput("Velvet.Quokka")
        tap(PeopleTags.ADD_CONFIRM)

        waitForTag(PeopleTags.LINK_ERROR)
        assertEquals("No second page for the same person", 1, people.everyone().size)
    }

    @Test
    @Config(qualifiers = COVER)
    fun aUsernameNeedsToSayWhereItIs() {
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        node(PeopleTags.ADD_HANDLE).performScrollTo().performTextInput(TYPED_USERNAME)
        tap(PeopleTags.ADD_CONFIRM)
        waitForTag(PeopleTags.LINK_ERROR)

        node(PeopleTags.LINK_ERROR).assertTextEquals(
            "Choose where that username is, or Other for an app or a site that isn't listed.",
        )
        assertEquals(0, people.everyone().size)
        click(PeopleTags.BACK)
        node(PeopleTags.ADD_SCREEN).assertDoesNotExist()
        node(PeopleTags.EMPTY).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun theSameNameIsAllowedWithAWarningButASimilarNameIsNot() {
        people.person(QUILLARA)
        showPeople()

        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        node(PeopleTags.ADD_NAME).performScrollTo().performTextInput(QUILLARA.uppercase())
        composeRule.onNodeWithText("You already have someone with this name", substring = true).assertIsDisplayed()
        node(PeopleTags.ADD_NAME).performTextReplacement(QUILLARIA)
        composeRule.onNodeWithText("You already have someone with this name", substring = true).assertDoesNotExist()
        tap(PeopleTags.ADD_CONFIRM)

        waitFor { model.peopleCount == 2 }
        assertEquals(setOf(QUILLARA, QUILLARIA), people.everyone().map { it.displayName }.toSet())
    }

    @Test
    @Config(qualifiers = COVER)
    fun eachRowShowsTheRealNameWithEachUsernameAndAppTheNicknameAndTheLastUpdate() {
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
            .assert(hasText("$QUILLARA ($QUILLARA_HANDLE · Hinge, $FICTIONAL_PHONE · Text messages)"))
            .assert(hasText("“$QUILLARA_NICKNAME”"))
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
    fun searchFindsPeopleByNameNicknameOrUsername() {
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
                val rows = composeRule.onAllNodes(hasTestTag(PeopleTags.row(id))).fetchSemanticsNodes()
                assertEquals("Searching “$text”", id in shown, rows.isNotEmpty())
            }
        }

        search("velisk", setOf(odran)) // A name, in lowercase.
        search(QUILLARA_NICKNAME.lowercase(), setOf(quillara)) // A confirmed nickname.
        search("@quillara.z", setOf(quillara)) // A username, with its @.
        search("quillara.z", setOf(quillara)) // A username without it: the name has a space there.
        search("555-0100", setOf(odran)) // A phone number, by its digits.
        search("zentrevo velisk", emptySet())
        node(PeopleTags.NO_MATCH).assertIsDisplayed()
        search("", setOf(quillara, odran))
    }
}
