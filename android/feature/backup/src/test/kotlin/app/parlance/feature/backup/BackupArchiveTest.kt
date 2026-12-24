package app.parlance.feature.backup

import app.parlance.core.backupparts.StoredPart
import app.parlance.core.vaultexport.ConversationSummary
import app.parlance.core.vaultexport.VaultExportCodec
import app.parlance.core.vaultexport.VaultPerson
import app.parlance.core.vaultexport.VaultRecords
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. Use the production file reader, with a small stand-in for the encrypted section store. */
class BackupArchiveTest {
    private val password = "TEST DATA password"
    private var local = ""
    private fun section(version: Int = 1) = StoredPart<String>(
        id = "voice", version = version,
        read = { local }, empty = { it.isEmpty() }, encode = { it }, decode = { it },
        save = { value ->
            local = value
            true
        },
    )

    private val codec = BackupArchiveCodec(setOf(section()))
    private val people = VaultRecords(people = listOf(VaultPerson("test-person", "Orla Testwell", 1, 1)))

    @Test
    fun oldFilesOpenWithoutAnyParts() {
        val text = VaultExportCodec().encode(people, 2L)
        val file = BackupFile.seal(text, password, BackupFile.FEWEST_ITERATIONS)
        val opened = codec.open(file, password)
        assertEquals(people, opened.records)
        assertTrue(opened.parts.isEmpty())
    }

    @Test
    fun sectionsSurviveWithoutPeopleAndRecheckBeforeWriting() = runBlocking {
        assertNull(codec.save(VaultRecords(), password))
        local = "TEST DATA saved"
        val file = checkNotNull(codec.save(VaultRecords(), password))
        assertTrue(BackupFile.hasParts(file))
        assertFalse(file.decodeToString().contains(local))
        local = ""
        val archive = codec.open(file, password)
        val entry = archive.parts.single()
        assertEquals("voice", entry.part.id)
        assertTrue(archive.records.people.isEmpty())
        assertNull(entry.part.export())
        local = "TEST DATA entered after preview"
        assertFalse(entry.part.restore(entry.bytes))
        assertEquals("TEST DATA entered after preview", local)
        assertTrue(entry.part.restore(entry.bytes, replace = true))
        assertEquals("TEST DATA saved", local)
        archive.clear()
        assertTrue(entry.bytes.all { it == 0.toByte() })
    }

    @Test
    fun conversationsStayOutAndUnknownVersionsCannotBeApplied() = runBlocking {
        val records = people.copy(conversations = listOf(ConversationSummary("test", "test-person", "TEST DATA chat", 1)))
        local = "TEST DATA style"
        val file = checkNotNull(codec.save(records, password))
        assertEquals(people, codec.open(file, password).records)
        val newer = BackupArchiveCodec(setOf(section(version = 2)))
        assertTrue(runCatching { newer.open(file, password) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { BackupArchiveCodec(setOf(section(), section())) }.isFailure)
    }
}
