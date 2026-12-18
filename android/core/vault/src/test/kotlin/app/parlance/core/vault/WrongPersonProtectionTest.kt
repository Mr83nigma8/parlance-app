package app.parlance.core.vault

import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wrong-person protection (spec §10): tries every way we could think of to make one person's data
 * leak into another's, and checks that none works. Uses the invented pair Quillara and Quillaria.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WrongPersonProtectionTest {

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

    /** TEST DATA: Quillara (first) and Quillaria (second), each with a handle, a fact and a session. */
    private suspend fun twoPeople(): Pair<ConnectionId, ConnectionId> =
        vault.createPerson(TestPeople.QUILLARA, TestPeople.QUILLARA_HANDLE) to
            vault.createPerson(TestPeople.QUILLARIA, TestPeople.QUILLARIA_HANDLE)

    @Test
    fun peopleAreFoundOnlyByTheirOwnConfirmedHandle() = runTest {
        val (a, b) = twoPeople()
        assertEquals(a, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
        assertEquals(b, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARIA_HANDLE))
        // Near misses, names and the same handle in another app match nobody.
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, "@quillar.zentrevo"))
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, "@quillaria.zentrev"))
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA))
        assertNull(vault.findByChannel(TestPeople.OTHER_APP, TestPeople.QUILLARA_HANDLE))
    }

    @Test
    fun peopleWithTheSameNameStayApart() = runTest {
        // TEST DATA: one invented name, used for two different people.
        val first = vault.createConnection("Morvessa Quint").id
        val second = vault.createConnection("Morvessa Quint").id
        assertNotEquals(first, second)
        vault.withConnection(first) { it.facts.add(FactCategory.NOTE, "First Morvessa's note", Provenance.USER_ENTERED) }
        vault.withConnection(second) { it.facts.add(FactCategory.NOTE, "Second Morvessa's note", Provenance.USER_ENTERED) }
        assertEquals(listOf("First Morvessa's note"), vault.withConnection(first) { s -> s.facts.all().map { it.text } })
        assertEquals(listOf("Second Morvessa's note"), vault.withConnection(second) { s -> s.facts.all().map { it.text } })
    }

    @Test
    fun aScopeSeesOnlyItsOwnPersonsData() = runTest {
        val (a, b) = twoPeople()
        for ((id, name, handle) in listOf(
            Triple(a, TestPeople.QUILLARA, TestPeople.QUILLARA_HANDLE),
            Triple(b, TestPeople.QUILLARIA, TestPeople.QUILLARIA_HANDLE),
        )) {
            vault.withConnection(id) { scope ->
                assertEquals(name, scope.connection().displayName)
                val facts = scope.facts.all()
                val links = scope.links.all()
                val sessions = scope.sessions.all()
                assertEquals(1, facts.size)
                assertEquals(1, links.size)
                assertEquals(1, sessions.size)
                val owners = facts.map { it.connectionId } + links.map { it.connectionId } + sessions.map { it.connectionId }
                assertTrue(owners.all { it == id })
                assertTrue(facts.single().text.startsWith(name))
                assertEquals(handle, links.single().handle)
            }
        }
    }

    @Test
    fun anotherPersonsFactCantBeReadChangedOrDeleted() = runTest {
        val (a, b) = twoPeople()
        val theirs = vault.withConnection(b) { it.facts.all().single() }
        vault.withConnection(a) { scope ->
            assertNull(scope.facts.get(theirs.id))
            expectFailure<NotInThisConnectionException> { scope.facts.correct(theirs.id, "Overwritten") }
            expectFailure<NotInThisConnectionException> { scope.facts.confirm(theirs.id) }
            expectFailure<NotInThisConnectionException> { scope.facts.delete(theirs.id) }
            assertTrue(scope.facts.all().none { it.id == theirs.id })
            assertTrue(scope.facts.forAssistance().none { it.id == theirs.id })
        }
        assertEquals(theirs, vault.withConnection(b) { it.facts.get(theirs.id) })
    }

    @Test
    fun anotherPersonsLinksAndSessionsCantBeTouched() = runTest {
        val (a, b) = twoPeople()
        val theirLink = vault.withConnection(b) { it.links.all().single() }
        val theirSession = vault.withConnection(b) { it.sessions.all().single() }
        vault.withConnection(a) { scope ->
            expectFailure<NotInThisConnectionException> { scope.links.unlink(theirLink.id) }
            assertNull(scope.sessions.get(theirSession.id))
            expectFailure<NotInThisConnectionException> { scope.sessions.end(theirSession.id, "Taken over") }
            expectFailure<NotInThisConnectionException> { scope.sessions.delete(theirSession.id) }
        }
        assertEquals(b, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARIA_HANDLE))
        assertEquals(theirSession, vault.withConnection(b) { it.sessions.get(theirSession.id) })
    }

    @Test
    fun aHandleThatBelongsToOnePersonCantBeLinkedToAnother() = runTest {
        val (a, b) = twoPeople()
        for (variant in listOf(TestPeople.QUILLARIA_HANDLE, "  @QUILLARIA.Zentrevo ", "quillaria.zentrevo")) {
            val refusal = expectFailure<ChannelLinkedElsewhereException> {
                vault.proposeLink(a, TestPeople.CHAT_APP, variant)
            }
            // The refusal doesn't say whose handle it is.
            val shown = "${refusal.message} $refusal"
            assertFalse(shown.contains("quillaria", ignoreCase = true))
            assertFalse(shown.contains(b.value))
        }
        assertEquals(b, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARIA_HANDLE))
    }

    @Test
    fun oneRequestCantReachASecondPerson() = runTest {
        val (a, b) = twoPeople()
        vault.withConnection(a) { scope ->
            expectFailure<CrossConnectionAccessException> { vault.withConnection(b) { it.facts.all() } }
            expectFailure<CrossConnectionAccessException> { vault.connections() }
            expectFailure<CrossConnectionAccessException> {
                vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARIA_HANDLE)
            }
            expectFailure<CrossConnectionAccessException> { vault.createConnection("Someone new") }
            expectFailure<CrossConnectionAccessException> { vault.deleteConnection(b) }
            expectFailure<CrossConnectionAccessException> { vault.proposeMerge(a, b) }
            expectFailure<CrossConnectionAccessException> { vault.proposeLink(a, TestPeople.OTHER_APP, "@new.handle") }
            // Child coroutines belong to the same request.
            expectFailure<CrossConnectionAccessException> {
                coroutineScope { async { vault.withConnection(b) { it.facts.all() } }.await() }
            }
            // The same person again is fine.
            assertEquals(1, vault.withConnection(a) { it.facts.all().size })
            assertEquals(1, scope.facts.all().size)
        }
        assertEquals(1, vault.withConnection(b) { it.facts.all().size })
    }

    @Test
    fun aScopeStopsWorkingWhenItsRequestEnds() = runTest {
        val (a, _) = twoPeople()
        val leaked = vault.withConnection(a) { it }
        expectFailure<IllegalStateException> { leaked.facts.all() }
        expectFailure<IllegalStateException> {
            leaked.facts.add(FactCategory.NOTE, "Written too late", Provenance.USER_ENTERED)
        }
        assertEquals(1, vault.withConnection(a) { it.facts.all().size })
    }

    @Test
    fun aScopeCantBeUsedFromAnotherPersonsRequest() = runTest {
        val (a, b) = twoPeople()
        val scopeOfA = CompletableDeferred<ConnectionScope>()
        val finish = CompletableDeferred<Unit>()
        val holder = launch {
            vault.withConnection(a) { scope ->
                scopeOfA.complete(scope)
                finish.await()
            }
        }
        val borrowed = scopeOfA.await()
        // While A's request is still open, its scope can't be used inside B's request or outside any request.
        expectFailure<CrossConnectionAccessException> { vault.withConnection(b) { borrowed.facts.all() } }
        expectFailure<CrossConnectionAccessException> { borrowed.facts.all() }
        finish.complete(Unit)
        holder.join()
        assertEquals(1, vault.withConnection(b) { it.facts.all().size })
    }

    @Test
    fun manyRequestsAtOnceNeverMixTwoPeople() = runTest {
        val (a, b) = twoPeople()
        coroutineScope {
            repeat(REQUESTS) { index ->
                launch(Dispatchers.Default) {
                    val (id, label) = if (index % 2 == 0) (a to "for A") else (b to "for B")
                    vault.withConnection(id) { scope ->
                        scope.facts.add(FactCategory.NOTE, "Note $index $label", Provenance.USER_ENTERED)
                        assertTrue(scope.facts.all().all { it.connectionId == id })
                    }
                }
            }
        }
        val notesOfA = vault.withConnection(a) { s -> s.facts.all().map { it.text } }
        val notesOfB = vault.withConnection(b) { s -> s.facts.all().map { it.text } }
        assertEquals(REQUESTS / 2 + 1, notesOfA.size)
        assertEquals(REQUESTS / 2 + 1, notesOfB.size)
        assertTrue(notesOfA.none { it.endsWith("for B") })
        assertTrue(notesOfB.none { it.endsWith("for A") })
    }

    @Test
    fun assistanceGetsOnlyThisPersonsConfirmedFacts() = runTest {
        val (a, b) = twoPeople()
        val guess = vault.withConnection(a) { it.facts.add(FactCategory.INTEREST, "Might like jazz", Provenance.INFERRED) }
        vault.withConnection(a) { it.facts.add(FactCategory.EVENT, "Concert in June", Provenance.IMPORTED) }
        val before = vault.withConnection(a) { it.facts.forAssistance() }
        assertEquals(1, before.size)
        assertTrue(before.all { it.connectionId == a && it.confirmed })

        vault.withConnection(a) { it.facts.confirm(guess.id) }
        val after = vault.withConnection(a) { s -> s.facts.forAssistance().map { it.id } }
        assertTrue(guess.id in after)
        val theirs = vault.withConnection(b) { s -> s.facts.all().map { it.id } }.toSet()
        assertTrue(after.none { it in theirs })
    }

    @Test
    fun mergingHappensOnlyAfterConfirmation() = runTest {
        val (a, b) = twoPeople()
        val proposal = vault.proposeMerge(a, b)
        assertEquals(TestPeople.QUILLARA, proposal.sourceName)
        assertEquals(TestPeople.QUILLARIA, proposal.targetName)
        assertEquals(listOf(1, 1, 1), listOf(proposal.factCount, proposal.linkCount, proposal.sessionCount))
        // Proposing changed nothing.
        assertEquals(a, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
        assertEquals(2, vault.connections().size)

        val merged = vault.confirmMerge(proposal)

        assertEquals(b, merged.id)
        assertEquals(listOf(b), vault.connections().map { it.id })
        expectFailure<ConnectionNotFoundException> { vault.withConnection(a) { } }
        assertEquals(b, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
        vault.withConnection(b) { scope ->
            assertEquals(2, scope.facts.all().size)
            assertEquals(2, scope.links.all().size)
            assertEquals(2, scope.sessions.all().size)
            assertTrue(scope.facts.all().all { it.connectionId == b })
        }
        expectFailure<ProposalNotFoundException> { vault.confirmMerge(proposal) }
    }

    @Test
    fun aMergeIsRefusedIfEitherPersonChangedSinceItWasProposed() = runTest {
        val (a, b) = twoPeople()
        val proposal = vault.proposeMerge(a, b)
        vault.withConnection(b) { it.facts.add(FactCategory.NOTE, "Added after the proposal", Provenance.USER_ENTERED) }
        expectFailure<ProposalOutdatedException> { vault.confirmMerge(proposal) }
        assertEquals(2, vault.connections().size)
        assertEquals(a, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
        expectFailure<IllegalArgumentException> { vault.proposeMerge(a, a) }
    }

    @Test
    fun aCancelledOrExpiredMergeNeverHappens() = runTest {
        val (a, b) = twoPeople()
        val cancelled = vault.proposeMerge(a, b)
        vault.cancel(cancelled)
        expectFailure<ProposalNotFoundException> { vault.confirmMerge(cancelled) }

        val late = vault.proposeMerge(a, b)
        test.clock.advance(PROPOSAL_LIFETIME.plusSeconds(1))
        expectFailure<ProposalExpiredException> { vault.confirmMerge(late) }
        assertEquals(2, vault.connections().size)
    }

    @Test
    fun splittingMovesOnlyTheChosenItemsAfterConfirmation() = runTest {
        // TEST DATA: one Connection that turned out to hold two invented people.
        val mixed = vault.createPerson(TestPeople.QUILLARA, TestPeople.QUILLARA_HANDLE)
        vault.confirmLink(vault.proposeLink(mixed, TestPeople.CHAT_APP, TestPeople.QUILLARIA_HANDLE))
        val wrongFact = vault.withConnection(mixed) {
            it.facts.add(FactCategory.FAVORITE, "Likes plums", Provenance.INFERRED)
        }
        val wrongLink = vault.withConnection(mixed) { s -> s.links.all().single { it.handle == TestPeople.QUILLARIA_HANDLE } }

        val proposal = vault.proposeSplit(
            mixed,
            TestPeople.QUILLARIA,
            facts = setOf(wrongFact.id),
            links = setOf(wrongLink.id),
        )
        assertEquals(mixed, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARIA_HANDLE))
        val split = vault.confirmSplit(proposal)

        assertEquals(TestPeople.QUILLARIA, split.displayName)
        assertEquals(split.id, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARIA_HANDLE))
        assertEquals(mixed, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
        vault.withConnection(split.id) { scope ->
            assertEquals(listOf(wrongFact.id), scope.facts.all().map { it.id })
            assertEquals(listOf(wrongLink.id), scope.links.all().map { it.id })
            assertTrue(scope.sessions.all().isEmpty())
        }
        vault.withConnection(mixed) { scope ->
            assertTrue(scope.facts.all().none { it.id == wrongFact.id })
            assertEquals(1, scope.facts.all().size)
            assertEquals(1, scope.links.all().size)
            assertEquals(1, scope.sessions.all().size)
        }
    }

    @Test
    fun aSplitCantTakeAnotherPersonsItemsOrNothing() = runTest {
        val (a, b) = twoPeople()
        val theirs = vault.withConnection(b) { it.facts.all().single() }
        expectFailure<NotInThisConnectionException> {
            vault.proposeSplit(a, "Someone new", facts = setOf(theirs.id))
        }
        expectFailure<IllegalArgumentException> { vault.proposeSplit(a, "Someone new") }
        assertEquals(2, vault.connections().size)
        assertEquals(theirs, vault.withConnection(b) { it.facts.get(theirs.id) })
    }

    private companion object {
        const val REQUESTS = 40
    }
}
