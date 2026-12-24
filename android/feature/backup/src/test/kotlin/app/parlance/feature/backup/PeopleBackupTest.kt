package app.parlance.feature.backup

import app.parlance.core.backupparts.restoredKeys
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

    @Test
    fun onlyFreshIdsCarryMarksEvenWithThreeIdenticalNames() {
        val left = old.add("Orla Testwell", "orla.left").value
        val right = old.add("Orla Testwell", "orla.right").value
        val here = new.add("Orla Testwell", "orla.here").value
        val marks = mapOf(left to "left", right to "right", "missing" to "orphan", "" to "general")
        val mapping = mutableMapOf<String, String>()
        runBlocking {
            val records = PeopleBackup(old.vault).read()
            val destination = PeopleBackup(new.vault)
            destination.restore(records, onAdded = { from, to -> mapping[from] = to }) { _, _ -> }
            val ids = destination.read().handles.associate { it.handle to it.personId }
            assertEquals(mapOf(left to ids.getValue("orla.left"), right to ids.getValue("orla.right")), mapping)
            assertFalse(here in mapping.values)
            assertEquals(
                mapOf(ids.getValue("orla.left") to "left", ids.getValue("orla.right") to "right", "" to "general"),
                marks.restoredKeys(mapping, general = ""),
            )
            mapping.clear()
            destination.restore(records, onAdded = { from, to -> mapping[from] = to }) { _, _ -> }
            assertTrue(mapping.isEmpty())
            assertTrue(marks.restoredKeys(mapping).isEmpty())
        }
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

    @Test
    fun twoSameNamePeopleNeverCollapseOntoOneExistingPerson() {
        // Backup has two different people named Orla: one with a note, one with no notes yet.
        old.add("Orla Testwell", null, "Likes tea")
        old.add("Orla Testwell")
        // Phone already has the first Orla.
        new.add("Orla Testwell", null, "Likes tea")

        val plan = runBlocking { PeopleBackup(new.vault).plan(PeopleBackup(old.vault).read()) }
        assertEquals(RestorePlan(inBackup = 2, alreadyHere = 1), plan)
        assertEquals(RestoreResult(added = 1, alreadyHere = 1, usernamesSkipped = 0, failed = 0), move())
        assertEquals(2, new.everyone().size)

        // Two identical empty-detail Orlas in a backup after a half-finished restore (1 already on phone).
        old.removeEveryone()
        new.removeEveryone()
        old.add("Orla Testwell")
        old.add("Orla Testwell")
        new.add("Orla Testwell")

        val retryPlan = runBlocking { PeopleBackup(new.vault).plan(PeopleBackup(old.vault).read()) }
        assertEquals(RestorePlan(inBackup = 2, alreadyHere = 1), retryPlan)
        assertEquals(RestoreResult(added = 1, alreadyHere = 1, usernamesSkipped = 0, failed = 0), move())
        assertEquals(2, new.everyone().size)
    }
}
