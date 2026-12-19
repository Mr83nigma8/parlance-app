package app.parlance.feature.connections

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.feature.connections.TestPeople.FICTIONAL_PHONE
import app.parlance.feature.connections.TestPeople.HINGE
import app.parlance.feature.connections.TestPeople.QUILLARA
import app.parlance.feature.connections.TestPeople.QUILLARA_HANDLE
import app.parlance.feature.connections.TestPeople.QUILLARA_HOBBY
import app.parlance.feature.connections.TestPeople.QUILLARIA
import app.parlance.feature.connections.TestPeople.QUILLARIA_HANDLE
import app.parlance.feature.connections.TestPeople.QUILLARIA_NOTE
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * Linking a handle, merging and splitting: each goes through the vault's proposal, shown side by
 * side, and changes nothing until the owner taps Confirm.
 */
class ProposalFlowTest : PeopleTestBase() {

    private fun startLink(channel: Channel, handle: String) {
        tap(PeopleTags.LINK_START)
        waitForTag(PeopleTags.HANDLE_FIELD)
        node(PeopleTags.NEXT).performScrollTo().assertIsNotEnabled()
        tap(PeopleTags.platform(channel.key))
        node(PeopleTags.HANDLE_FIELD).performScrollTo().performTextInput(handle)
        tap(PeopleTags.NEXT)
    }

    @Test
    @Config(qualifiers = COVER)
    fun linkingAHandleShowsThePersonAndTheHandleSideBySideBeforeAnythingIsLinked() {
        val quillara = people.person(QUILLARA)
        showPeople()
        open(quillara)

        startLink(HINGE, QUILLARA_HANDLE)
        waitForTag(PeopleTags.CONFIRM_START)

        assertSideBySide()
        assertInside(PeopleTags.CONFIRM_START, QUILLARA)
        assertInside(PeopleTags.CONFIRM_END, QUILLARA_HANDLE)
        assertInside(PeopleTags.CONFIRM_END, "Hinge")
        assertNull("Nothing is linked before Confirm", people.owner(HINGE, QUILLARA_HANDLE))

        tap(PeopleTags.CONFIRM)
        waitFor { model.flow == null && !model.busy }
        waitForOnPage("$QUILLARA_HANDLE · Hinge")

        assertEquals(quillara, people.owner(HINGE, QUILLARA_HANDLE))
        text("Username linked.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = INNER)
    fun cancellingALinkLinksNothingAndKeepsWhatWasTyped() {
        val quillara = people.person(QUILLARA)
        showPeople()
        open(quillara)

        startLink(Channel.SMS, FICTIONAL_PHONE)
        waitForTag(PeopleTags.CONFIRM_START)
        assertSideBySide()
        tap(PeopleTags.CANCEL)

        waitForTag(PeopleTags.HANDLE_FIELD)
        node(PeopleTags.HANDLE_FIELD).assert(hasText(FICTIONAL_PHONE))
        click(PeopleTags.BACK)
        waitFor { model.flow == null }
        node(PeopleTags.PERSON_PAGE).assertIsDisplayed()
        assertNull(people.owner(Channel.SMS, FICTIONAL_PHONE))
        assertEquals(emptyList<ChannelLink>(), people.links(quillara))
    }

    @Test
    @Config(qualifiers = COVER)
    fun aHandleSomeoneElseHasIsRefusedWithoutSayingWho() {
        val quillara = people.person(QUILLARA)
        val quillaria = people.person(QUILLARIA)
        people.link(quillaria, HINGE, QUILLARIA_HANDLE)
        showPeople()
        open(quillara)

        // The same handle, typed differently: handles are compared without case, spaces or a leading @.
        startLink(HINGE, " QUILLARIA.Zentrevo ")
        waitForTag(PeopleTags.LINK_ERROR)

        node(PeopleTags.LINK_ERROR).assertTextEquals(
            "That username is already linked to someone else in X Vault. If they're the same person, merge them first.",
        )
        composeRule.onAllNodesWithText(QUILLARIA, substring = true).assertCountEquals(0)
        assertEquals(emptyList<ChannelLink>(), people.links(quillara))
        assertEquals(quillaria, people.owner(HINGE, QUILLARIA_HANDLE))
    }

    @Test
    @Config(qualifiers = COVER)
    fun mergingShowsBothPeopleSideBySideAndMovesEverythingIntoTheOneKept() {
        val quillara = people.person(QUILLARA) { facts.add(FactCategory.HOBBY, QUILLARA_HOBBY, Provenance.USER_ENTERED) }
        people.link(quillara, HINGE, QUILLARA_HANDLE)
        val quillaria = people.person(QUILLARIA) { facts.add(FactCategory.NOTE, QUILLARIA_NOTE, Provenance.USER_ENTERED) }
        people.link(quillaria, Channel.SMS, FICTIONAL_PHONE)
        showPeople()
        open(quillara)

        tap(PeopleTags.MERGE_START)
        waitForTag(PeopleTags.mergeCandidate(quillaria))
        node(PeopleTags.mergeCandidate(quillara)).assertDoesNotExist()
        tap(PeopleTags.mergeCandidate(quillaria))
        waitForTag(PeopleTags.CONFIRM_START)

        assertSideBySide()
        assertInside(PeopleTags.CONFIRM_START, QUILLARA)
        assertInside(PeopleTags.CONFIRM_START, "$QUILLARA_HANDLE · Hinge")
        assertInside(PeopleTags.CONFIRM_END, QUILLARIA)
        assertInside(PeopleTags.CONFIRM_END, "$FICTIONAL_PHONE · Text messages")
        assertEquals("Nothing changes before Confirm", 2, people.everyone().size)

        // Keep the other one instead: the same two people, the other way round.
        tap(PeopleTags.SWAP)
        waitFor { (model.flow as? PeopleFlow.ConfirmMerge)?.keep?.id == quillaria }
        waitForTag(PeopleTags.CONFIRM_START)
        assertInside(PeopleTags.CONFIRM_START, QUILLARIA)
        assertInside(PeopleTags.CONFIRM_END, QUILLARA)

        tap(PeopleTags.CONFIRM)
        waitFor { model.flow == null && !model.busy }
        waitForPage(quillaria)

        assertEquals(listOf(quillaria), people.everyone().map { it.id })
        assertEquals(setOf(QUILLARA_HOBBY, QUILLARIA_NOTE), people.facts(quillaria).map { it.text }.toSet())
        assertEquals(quillaria, people.owner(HINGE, QUILLARA_HANDLE))
        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARIA)
        text("Merged into one person.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = INNER)
    fun cancellingAMergeChangesNothing() {
        val quillara = people.quillara()
        val quillaria = people.quillaria()
        showPeople()
        open(quillara)

        tap(PeopleTags.MERGE_START)
        tap(PeopleTags.mergeCandidate(quillaria))
        waitForTag(PeopleTags.CONFIRM_START)
        assertSideBySide()
        tap(PeopleTags.CANCEL)
        waitForTag(PeopleTags.mergeCandidate(quillaria))
        click(PeopleTags.BACK)
        waitFor { model.flow == null }

        node(PeopleTags.PERSON_NAME).assertTextEquals(QUILLARA)
        assertEquals(2, people.everyone().size)
        assertEquals(quillara, people.owner(HINGE, QUILLARA_HANDLE))
        assertEquals(quillaria, people.owner(HINGE, QUILLARIA_HANDLE))
    }

    @Test
    @Config(qualifiers = INNER)
    fun splittingShowsWhatStaysAndWhatMovesSideBySide() {
        val quillara = people.person(QUILLARA) {
            facts.add(FactCategory.HOBBY, QUILLARA_HOBBY, Provenance.USER_ENTERED)
            facts.add(FactCategory.NOTE, QUILLARIA_NOTE, Provenance.USER_ENTERED)
        }
        people.link(quillara, HINGE, QUILLARA_HANDLE)
        val phone = people.link(quillara, Channel.SMS, FICTIONAL_PHONE)
        val note = people.fact(quillara, QUILLARIA_NOTE)
        showPeople()
        open(quillara)

        tap(PeopleTags.SPLIT_START)
        waitForTag(PeopleTags.SPLIT_NAME)
        node(PeopleTags.NEXT).performScrollTo().assertIsNotEnabled()
        tap(PeopleTags.splitFact(note.id))
        tap(PeopleTags.splitLink(phone.id))
        node(PeopleTags.SPLIT_NAME).performScrollTo().performTextInput(QUILLARIA)
        tap(PeopleTags.NEXT)
        waitForTag(PeopleTags.CONFIRM_START)

        assertSideBySide()
        assertInside(PeopleTags.CONFIRM_START, "Stays with $QUILLARA")
        assertInside(PeopleTags.CONFIRM_START, "Hobbies: $QUILLARA_HOBBY")
        assertInside(PeopleTags.CONFIRM_START, "$QUILLARA_HANDLE · Hinge")
        assertInside(PeopleTags.CONFIRM_END, "Moves to $QUILLARIA")
        assertInside(PeopleTags.CONFIRM_END, "Notes: $QUILLARIA_NOTE")
        assertInside(PeopleTags.CONFIRM_END, "$FICTIONAL_PHONE · Text messages")
        assertEquals("Nothing changes before Confirm", 1, people.everyone().size)

        tap(PeopleTags.CONFIRM)
        waitFor { model.flow == null && !model.busy }
        waitUntilSettled()

        val everyone = people.everyone()
        assertEquals(2, everyone.size)
        val newPerson = everyone.single { it.id != quillara }
        assertEquals(QUILLARIA, newPerson.displayName)
        assertEquals(listOf(QUILLARIA_NOTE), people.facts(newPerson.id).map { it.text })
        assertEquals(listOf(QUILLARA_HOBBY), people.facts(quillara).map { it.text })
        assertEquals(newPerson.id, people.owner(Channel.SMS, FICTIONAL_PHONE))
        assertEquals(quillara, people.owner(HINGE, QUILLARA_HANDLE))
        text("Split. The other person is now in your list.").assertIsDisplayed()
        waitForTag(PeopleTags.row(newPerson.id))
    }

    @Test
    @Config(qualifiers = COVER)
    fun aProposalThatWaitedTooLongChangesNothing() {
        val quillara = people.quillara()
        val quillaria = people.quillaria()
        showPeople()
        open(quillara)
        tap(PeopleTags.MERGE_START)
        tap(PeopleTags.mergeCandidate(quillaria))
        waitForTag(PeopleTags.CONFIRM_START)

        people.clock.advance(Duration.ofMinutes(11))
        tap(PeopleTags.CONFIRM)
        waitForTag(PeopleTags.NOTICE)

        text("That waited more than 10 minutes, so nothing changed. Please start again.").assertIsDisplayed()
        node(PeopleTags.CONFIRM_START).assertDoesNotExist()
        assertEquals(2, people.everyone().size)
        assertEquals(quillaria, people.owner(HINGE, QUILLARIA_HANDLE))
    }
}
