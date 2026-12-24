package app.parlance.feature.backup

import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Moving people from one phone to another. TEST DATA: invented people. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PeopleBackupTest {
    private val old = TestPhone()
    private val new = TestPhone()

    @After
    fun close() {
        old.close()
        new.close()
    }

    private fun move(): RestoreResult = runBlocking {
        PeopleBackup(new.vault).restore(PeopleBackup(old.vault).read()) { _, _ -> }
    }

    @Test
    fun everyoneArrivesWithTheirOwnDetailsAndUsernames() {
        old.add("Orla Testwell", "orla.t", "Likes tea", "Has a dog")
        old.add("Orla Testwell", "orla_two", "Plays cello")
        old.add("Bo Sample")
        assertEquals(RestoreResult(added = 3, alreadyHere = 0, usernamesSkipped = 0, failed = 0), move())
        assertEquals(old.everyone(), new.everyone())
    }

    @Test
    fun restoringAgainAddsNobodyTwice() {
        old.add("Orla Testwell", "orla.t", "Likes tea")
        move()
        val plan = runBlocking { PeopleBackup(new.vault).plan(PeopleBackup(old.vault).read()) }
        assertEquals(RestorePlan(inBackup = 1, alreadyHere = 1), plan)
        assertEquals(0, move().added)
        assertEquals(1, new.everyone().size)
    }

    @Test
    fun someoneHereWithTheSameNameIsNeverChanged() {
        old.add("Orla Testwell", "orla.t", "Likes tea")
        new.add("Orla Testwell", "ORLA.T", "Hates tea")
        assertEquals(RestoreResult(added = 1, alreadyHere = 0, usernamesSkipped = 1, failed = 0), move())
        val expected = listOf(
            Triple("Orla Testwell", listOf("Hates tea"), listOf("ORLA.T")),
            Triple("Orla Testwell", listOf("Likes tea"), emptyList<String>()),
        )
        assertEquals(expected, new.everyone())
    }

    @Test
    fun detailsStayConfirmedOrUnconfirmed() {
        val id = old.add("Bo Sample")
        runBlocking {
            old.vault.withConnection(id) { scope ->
                scope.facts.add(FactCategory.HOBBY, "Maybe climbing", Provenance.INFERRED)
                scope.facts.confirm(scope.facts.add(FactCategory.HOBBY, "Chess", Provenance.IMPORTED).id)
            }
        }
        move()
        val facts = runBlocking {
            new.vault.withConnection(new.vault.connections().single().id) { it.facts.all() }
        }.associateBy { it.text }
        assertFalse(facts.getValue("Maybe climbing").confirmed)
        assertEquals(Provenance.INFERRED, facts.getValue("Maybe climbing").provenance)
        assertTrue(facts.getValue("Chess").confirmed)
        assertEquals(Provenance.IMPORTED, facts.getValue("Chess").provenance)
    }
}
