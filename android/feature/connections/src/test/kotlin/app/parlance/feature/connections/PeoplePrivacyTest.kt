package app.parlance.feature.connections

import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.feature.connections.TestPeople.FICTIONAL_PHONE
import app.parlance.feature.connections.TestPeople.OTHER_CHANNEL
import app.parlance.feature.connections.TestPeople.OTHER_PLATFORM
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
import app.parlance.feature.connections.TestPeople.TYPED_HANDLE
import app.parlance.feature.connections.TestPeople.TYPED_NOTE
import app.parlance.feature.connections.TestPeople.TYPED_SEARCH
import app.parlance.feature.connections.TestPeople.TYPED_REAL_NAME
import app.parlance.feature.connections.TestPeople.TYPED_SPLIT_NAME
import app.parlance.feature.connections.TestPeople.TYPED_USERNAME
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * Privacy (issue #56): saved state holds the open person's ID and nothing about anyone; the state
 * objects' toString() shows IDs only; and the screens' code logs nothing.
 */
class PeoplePrivacyTest : PeopleTestBase() {

    /** Everything personal the tests store or type. None of it may reach saved state. */
    private val personalTexts = listOf(
        QUILLARA, QUILLARIA, QUILLARA_NICKNAME, QUILLARA_HANDLE, QUILLARIA_HANDLE, QUILLARA_HOBBY,
        QUILLARA_SUGGESTED_FOOD, QUILLARA_IMPORTED_INTEREST, QUILLARIA_NOTE, QUILLARIA_DATE_IDEA,
        FICTIONAL_PHONE, TYPED_NOTE, TYPED_SEARCH, TYPED_SPLIT_NAME, TYPED_HANDLE, TYPED_USERNAME, TYPED_REAL_NAME,
        OTHER_PLATFORM, OTHER_CHANNEL.key,
    )

    private fun assertSavedStateHoldsOnly(open: ConnectionId) {
        val saved = savedState()
        assertTrue("Saved state should hold the open person's ID, so this check sees it", saved.mentions(open.value))
        personalTexts.forEach { text -> assertFalse("Saved state holds “$text”", saved.mentions(text)) }
    }

    @Test
    @Config(qualifiers = COVER)
    fun savedStateHoldsNoNameDetailSearchOrTypedTextOnTheCoverScreen() {
        val quillara = people.quillara()
        people.quillaria()
        showPeople()
        node(PeopleTags.SEARCH).performTextInput(TYPED_SEARCH)
        open(quillara)
        tap(PeopleTags.addDetail(FactCategory.NOTE))
        node(PeopleTags.DIALOG_FIELD).performTextInput(TYPED_NOTE)

        assertSavedStateHoldsOnly(quillara)
    }

    @Test
    @Config(qualifiers = INNER)
    fun savedStateHoldsNothingTypedWhileSplittingOnTheInnerScreen() {
        val quillara = people.quillara()
        showPeople()
        open(quillara)
        tap(PeopleTags.SPLIT_START)
        waitForTag(PeopleTags.SPLIT_NAME)
        tap(PeopleTags.splitFact(people.fact(quillara, QUILLARA_HOBBY).id))
        node(PeopleTags.SPLIT_NAME).performScrollTo().performTextInput(TYPED_SPLIT_NAME)

        assertSavedStateHoldsOnly(quillara)
    }

    @Test
    @Config(qualifiers = INNER)
    fun savedStateHoldsNothingFromALinkWaitingForConfirmation() {
        val quillara = people.quillara()
        people.quillaria()
        showPeople()
        open(quillara)
        tap(PeopleTags.LINK_START)
        tap(PeopleTags.platform(Channel.SMS.key))
        node(PeopleTags.HANDLE_FIELD).performScrollTo().performTextInput(TYPED_HANDLE)
        tap(PeopleTags.NEXT)
        waitForTag(PeopleTags.CONFIRM_START)

        assertSavedStateHoldsOnly(quillara)
    }

    @Test
    @Config(qualifiers = COVER)
    fun savedStateHoldsNothingTypedInAddPerson() {
        people.quillara()
        showPeople()
        tap(PeopleTags.ADD_PERSON)
        waitForTag(PeopleTags.ADD_SCREEN)
        node(PeopleTags.ADD_NAME).performScrollTo().performTextInput(TYPED_REAL_NAME)
        tap(PeopleTags.PLATFORM_OTHER)
        node(PeopleTags.OTHER_PLATFORM_FIELD).performScrollTo().performTextInput(OTHER_PLATFORM)
        node(PeopleTags.ADD_HANDLE).performScrollTo().performTextInput(TYPED_USERNAME)

        val saved = savedState()
        personalTexts.forEach { text -> assertFalse("Saved state holds “$text”", saved.mentions(text)) }
    }

    @Test
    fun theScreensStateShowsOnlyIdsInToString() {
        val quillara = people.quillara()
        val quillaria = people.quillaria()
        val fact = people.fact(quillara, QUILLARA_HOBBY)
        val link = people.links(quillara).single()
        val row = PersonRow(quillara, QUILLARA, listOf(QUILLARA_NICKNAME), listOf(link), Instant.EPOCH)
        val page = PersonPage(quillara, QUILLARA, Instant.EPOCH, people.facts(quillara), people.links(quillara), 0)
        val summary = PersonSummary(quillara, QUILLARA, listOf(QUILLARA_NICKNAME), listOf(link), 4, 0)
        val other = PersonSummary(quillaria, QUILLARIA, emptyList(), people.links(quillaria), 2, 0)
        val (linkProposal, mergeProposal, splitProposal) = runBlocking {
            Triple(
                people.vault.proposeLink(quillara, Channel.SMS, FICTIONAL_PHONE),
                people.vault.proposeMerge(sourceId = quillaria, targetId = quillara),
                people.vault.proposeSplit(quillara, TYPED_SPLIT_NAME, facts = setOf(fact.id)),
            )
        }
        val form = PeopleFlow.LinkHandle(quillara, PlatformChoice(listed = Channel.SMS), FICTIONAL_PHONE)
        val otherPlatform = PlatformChoice(other = true, otherName = OTHER_PLATFORM)
        val choice = PeopleFlow.ChooseSplit(quillara, setOf(fact.id), emptySet(), TYPED_SPLIT_NAME)
        val states: List<Any> = listOf(
            row,
            ListState.Ready(listOf(row)),
            page,
            PageState.Ready(page),
            summary,
            AddPersonForm(TYPED_REAL_NAME, otherPlatform, TYPED_USERNAME),
            otherPlatform,
            PeopleFlow.EditText(quillara, EditTarget.Name, QUILLARIA),
            PeopleFlow.EditText(quillara, EditTarget.NewDetail(FactCategory.NOTE), TYPED_NOTE),
            PeopleFlow.EditText(quillara, EditTarget.Detail(fact.id, fact.category, Provenance.USER_ENTERED, QUILLARA_HOBBY), TYPED_NOTE),
            EditTarget.Detail(fact.id, fact.category, Provenance.INFERRED, QUILLARA_HOBBY),
            PeopleDialog.DeleteDetail(quillara, fact.id, QUILLARA_HOBBY),
            PeopleDialog.Unlink(quillara, link.id, link.channel, QUILLARA_HANDLE),
            PeopleDialog.DeletePerson(quillara, QUILLARA, 4, 1, 0),
            form,
            PeopleFlow.ConfirmLink(quillara, linkProposal, summary, form),
            PeopleFlow.ChooseMerge(quillara),
            PeopleFlow.ConfirmMerge(quillara, mergeProposal, summary, other),
            choice,
            PeopleFlow.ConfirmSplit(quillara, splitProposal, choice),
        )
        states.forEach { state ->
            val shown = state.toString()
            personalTexts.forEach { text -> assertFalse("${state.javaClass.name}.toString() shows “$text”", shown.contains(text)) }
        }
    }

    @Test
    fun theScreensCodeLogsNothingAndNeverUsesTheTestVault() {
        val sources = File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associate { it.name to it.readText() }
        val expected = listOf("PeopleViewModel.kt", "PeopleScreen.kt", "PersonPagePane.kt", "PeopleFlows.kt", "PeopleDialogs.kt")
        assertTrue(sources.keys.toString(), sources.keys.containsAll(expected))

        fun filesMentioning(pattern: Regex) = sources.filterValues { pattern.containsMatchIn(it) }.keys.sorted()
        assertEquals(emptyList<String>(), filesMentioning(Regex("""\bLog\.|println\(|printStackTrace|Timber""")))
        assertEquals(emptyList<String>(), filesMentioning(Regex("""(?i)unencryptedVaultForTests""")))
        assertEquals("Nothing personal goes into saved state but the open person's ID", listOf("PeopleViewModel.kt"), filesMentioning(Regex("""savedState\[|rememberSaveable""")))
    }
}
