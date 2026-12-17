package app.parlance.core.vault

import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Deleting a Connection really deletes its data: every row, and the text in the database files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DeletionTest {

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
    fun deletingAPersonRemovesEveryRowTheyOwned() = runTest {
        val a = vault.createPerson(TestPeople.QUILLARA, TestPeople.QUILLARA_HANDLE)
        val b = vault.createPerson(TestPeople.QUILLARIA, TestPeople.QUILLARIA_HANDLE)
        val tables = test.tablesWithConnectionColumn()
        assertEquals(setOf("channel_links", "facts", "sessions"), tables.toSet())
        tables.forEach { table -> assertTrue("nothing in $table to delete", test.countRows(table, a) > 0) }

        assertTrue(vault.deleteConnection(a))

        tables.forEach { table ->
            assertEquals("rows left in $table", 0L, test.countRows(table, a))
            assertTrue("the other person lost rows in $table", test.countRows(table, b) > 0)
        }
        assertEquals(listOf("0"), test.query("SELECT COUNT(*) FROM connections WHERE id = ?", 0, a.value))
        assertNull(vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
        expectFailure<ConnectionNotFoundException> { vault.withConnection(a) { } }
        assertFalse(vault.deleteConnection(a))
        assertEquals(listOf(b), vault.connections().map { it.id })
    }

    @Test
    fun everyTableIsCoveredByDeletion() = runTest {
        // A new table must be added to deleteConnection, and then here, before this passes again.
        vault.createConnection("Anyone (invented)")
        assertEquals(setOf("connections", "channel_links", "facts", "sessions"), test.userTables().toSet())
    }

    @Test
    fun deletedTextIsGoneFromTheDatabaseFiles() = runTest {
        // TEST DATA: invented marker text that's easy to find in the raw files.
        val a = vault.createConnection("Zarkmarker Alpha")
        vault.confirmLink(vault.proposeLink(a.id, TestPeople.CHAT_APP, "@zarkmarker.alpha.handle"))
        vault.withConnection(a.id) { scope ->
            scope.facts.add(FactCategory.NOTE, "zarkmarker-alpha-fact", Provenance.USER_ENTERED)
            scope.sessions.start(null, "zarkmarker-alpha-session")
        }
        val b = vault.createConnection("Zarkmarker Bravo")
        vault.withConnection(b.id) { it.facts.add(FactCategory.NOTE, "zarkmarker-bravo-fact", Provenance.USER_ENTERED) }
        val markersOfA = listOf("Zarkmarker Alpha", "zarkmarker.alpha.handle", "zarkmarker-alpha-fact", "zarkmarker-alpha-session")

        // This test database isn't encrypted, so before deletion the text is plainly in its files.
        markersOfA.forEach { assertTrue("the check can't see \"$it\" before deletion", test.filesContain(it)) }

        assertTrue(vault.deleteConnection(a.id))

        markersOfA.forEach { assertFalse("\"$it\" is still in the database files", test.filesContain(it)) }
        assertTrue("the other person's text must stay", test.filesContain("zarkmarker-bravo-fact"))
    }
}
