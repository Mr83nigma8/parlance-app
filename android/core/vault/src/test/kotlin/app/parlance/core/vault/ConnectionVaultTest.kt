package app.parlance.core.vault

import app.parlance.core.model.Channel
import app.parlance.core.model.Connection
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.di.VaultModule
import java.io.File
import java.time.Duration
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The vault's everyday behavior: Connections, facts, links, sessions and proposals. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ConnectionVaultTest {

    private lateinit var test: TestVault
    private val vault get() = test.vault

    @Before
    fun setUp() {
        test = TestVault()
    }

    @After
    fun tearDown() {
        test.close()
    }

    @Test
    fun connectionsAreCreatedListedAndRenamed() = runTest {
        val first = vault.createConnection("  ${TestPeople.QUILLARA}  ")
        val second = vault.createConnection(TestPeople.QUILLARIA)
        assertEquals(TestPeople.QUILLARA, first.displayName)
        assertEquals(listOf(first.id, second.id), vault.connections().map { it.id })

        val renamed = vault.withConnection(first.id) { it.rename("Quill") }
        assertEquals("Quill", renamed.displayName)
        assertEquals("Quill", vault.connections().first { it.id == first.id }.displayName)
        assertEquals(TestPeople.QUILLARIA, vault.connections().first { it.id == second.id }.displayName)
    }

    @Test
    fun emptyOrOverlongTextIsRefused() = runTest {
        expectFailure<IllegalArgumentException> { vault.createConnection("   ") }
        expectFailure<IllegalArgumentException> { vault.createConnection("x".repeat(Connection.MAX_NAME_LENGTH + 1)) }
        val id = vault.createConnection(TestPeople.QUILLARA).id
        vault.withConnection(id) { scope ->
            expectFailure<IllegalArgumentException> { scope.facts.add(FactCategory.NOTE, " ", Provenance.USER_ENTERED) }
            expectFailure<IllegalArgumentException> {
                scope.facts.add(FactCategory.NOTE, "x".repeat(Fact.MAX_TEXT_LENGTH + 1), Provenance.USER_ENTERED)
            }
            expectFailure<IllegalArgumentException> { scope.rename("") }
            assertTrue(scope.facts.all().isEmpty())
        }
        expectFailure<IllegalArgumentException> { vault.proposeLink(id, TestPeople.CHAT_APP, "  ") }
    }

    @Test
    fun factsKeepTheirProvenanceAndOnlyTypedFactsStartConfirmed() = runTest {
        val id = vault.createConnection(TestPeople.QUILLARA).id
        vault.withConnection(id) { scope ->
            // TEST DATA: invented facts.
            val typed = scope.facts.add(FactCategory.BIRTHDAY, "Birthday in May", Provenance.USER_ENTERED)
            val imported = scope.facts.add(FactCategory.INTEREST, "Likes bouldering", Provenance.IMPORTED)
            val inferred = scope.facts.add(FactCategory.PREFERENCE, "Prefers mornings", Provenance.INFERRED)
            assertTrue(typed.confirmed)
            assertFalse(imported.confirmed)
            assertFalse(inferred.confirmed)
            assertEquals(listOf(typed, imported, inferred), scope.facts.all())
            assertEquals(listOf(typed), scope.facts.forAssistance())

            val confirmed = scope.facts.confirm(inferred.id)
            assertTrue(confirmed.confirmed)
            assertEquals(Provenance.INFERRED, confirmed.provenance)
            assertEquals(listOf(typed.id, inferred.id), scope.facts.forAssistance().map { it.id })

            val corrected = scope.facts.correct(imported.id, "Likes climbing gyms")
            assertEquals("Likes climbing gyms", corrected.text)
            assertEquals(Provenance.USER_ENTERED, corrected.provenance)
            assertTrue(corrected.confirmed)

            scope.facts.delete(typed.id)
            assertNull(scope.facts.get(typed.id))
            assertEquals(listOf(imported.id, inferred.id), scope.facts.all().map { it.id })
        }
    }

    @Test
    fun sessionsKeepTheUsersOwnNote() = runTest {
        val id = vault.createConnection(TestPeople.QUILLARA).id
        vault.withConnection(id) { scope ->
            // TEST DATA: invented notes.
            val started = scope.sessions.start(TestPeople.CHAT_APP, "Planning a walk")
            assertNull(started.endedAt)
            val ended = scope.sessions.end(started.id)
            assertNotNull(ended.endedAt)
            assertEquals("Planning a walk", ended.note)

            val inPerson = scope.sessions.start(channel = null)
            val endedWithNote = scope.sessions.end(inPerson.id, "Coffee went well")
            assertNull(endedWithNote.channel)
            assertEquals("Coffee went well", endedWithNote.note)

            scope.sessions.delete(started.id)
            assertEquals(listOf(inPerson.id), scope.sessions.all().map { it.id })
        }
    }

    @Test
    fun aLinkExistsOnlyAfterTheUserConfirmsIt() = runTest {
        val id = vault.createConnection(TestPeople.QUILLARA).id
        val proposal = vault.proposeLink(id, TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE)
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))

        val link = vault.confirmLink(proposal)

        assertEquals(id, vault.findByChannel(TestPeople.CHAT_APP, "QUILLARA.zentrevo"))
        assertEquals(listOf(link), vault.withConnection(id) { it.links.all() })
        expectFailure<ChannelAlreadyLinkedException> {
            vault.proposeLink(id, TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE)
        }
        vault.withConnection(id) { it.links.unlink(link.id) }
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
    }

    @Test
    fun phoneNumbersLinkByTheirDigits() = runTest {
        val id = vault.createConnection(TestPeople.QUILLARA).id
        vault.confirmLink(vault.proposeLink(id, Channel.SMS, TestPeople.FICTIONAL_PHONE))
        assertEquals(id, vault.findByChannel(Channel.SMS, "+15550100142"))
        assertNull(vault.findByChannel(Channel.SMS, "+15550100143"))
    }

    @Test
    fun aProposalWorksOnceAndOnlyBeforeItExpires() = runTest {
        val id = vault.createConnection(TestPeople.QUILLARA).id
        val late = vault.proposeLink(id, TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE)
        test.clock.advance(Duration.ofMinutes(11))
        expectFailure<ProposalExpiredException> { vault.confirmLink(late) }
        expectFailure<ProposalNotFoundException> { vault.confirmLink(late) }
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))

        val onTime = vault.proposeLink(id, TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE)
        vault.confirmLink(onTime)
        expectFailure<ProposalNotFoundException> { vault.confirmLink(onTime) }

        val cancelled = vault.proposeLink(id, TestPeople.CHAT_APP, "@another.handle")
        vault.cancel(cancelled)
        expectFailure<ProposalNotFoundException> { vault.confirmLink(cancelled) }
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, "@another.handle"))
    }

    @Test
    fun aProposalIsRefusedIfTheConnectionChangedSince() = runTest {
        val id = vault.createConnection(TestPeople.QUILLARA).id
        val proposal = vault.proposeLink(id, TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE)
        vault.withConnection(id) { it.facts.add(FactCategory.NOTE, "Changed meanwhile", Provenance.USER_ENTERED) }
        expectFailure<ProposalOutdatedException> { vault.confirmLink(proposal) }
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
    }

    @Test
    fun aDeletedConnectionCantBeOpenedOrWrittenTo() = runTest {
        val id = vault.createConnection(TestPeople.QUILLARA).id
        val proposal = vault.proposeLink(id, TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE)
        assertTrue(vault.deleteConnection(id))
        expectFailure<ConnectionNotFoundException> { vault.withConnection(id) { } }
        // Proposals for a deleted Connection are dropped with it.
        expectFailure<ProposalNotFoundException> { vault.confirmLink(proposal) }
    }

    @Test
    fun providingTheVaultOpensNothing() {
        val app = RuntimeEnvironment.getApplication()
        val provided = VaultModule.provideConnectionVault(app)
        assertTrue(provided is RoomConnectionVault)
        assertFalse(app.getDatabasePath(DATABASE_FILE_NAME).exists())
        assertFalse(File(app.noBackupFilesDir, KEY_FILE_NAME).exists())
    }
}
