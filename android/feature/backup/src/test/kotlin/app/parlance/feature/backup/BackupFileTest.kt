package app.parlance.feature.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** The encrypted file. TEST DATA, mostly with fewer key rounds than real backups to keep it quick. */
class BackupFileTest {
    private fun seal() = BackupFile.seal(TEXT, PASSWORD, BackupFile.FEWEST_ITERATIONS)

    @Test
    fun opensWithItsPasswordOnly() {
        val file = seal()
        assertEquals(TEXT, BackupFile.open(file, PASSWORD))
        assertThrows(WrongPasswordException::class.java) { BackupFile.open(file, "$PASSWORD ") }
        assertFalse("Nothing readable in the file", file.toString(Charsets.ISO_8859_1).contains("Orla"))
        assertFalse("Encrypted differently each time", file.contentEquals(seal()))
    }

    @Test
    fun aRealBackupOpensWithTheFullKeyRounds() {
        assertEquals(TEXT, BackupFile.open(BackupFile.seal(TEXT, PASSWORD), PASSWORD))
    }

    @Test
    fun aChangedFileDoesntOpen() {
        val file = seal()
        // In the salt, the nonce, the text and the seal at the end.
        for (index in listOf(12, 30, 45, file.lastIndex)) {
            val changed = file.copyOf()
            changed[index] = (changed[index].toInt() xor 1).toByte()
            assertThrows("Byte $index", WrongPasswordException::class.java) { BackupFile.open(changed, PASSWORD) }
        }
    }

    @Test
    fun otherFilesAndMadeUpKeyRoundsAreRefused() {
        assertThrows(NotABackupException::class.java) { BackupFile.open("a photo".toByteArray(), PASSWORD) }
        assertThrows(NotABackupException::class.java) { BackupFile.open(ByteArray(200), PASSWORD) }
        for (value in listOf(0, 0x7F)) {
            val file = seal()
            for (index in 8..11) file[index] = value.toByte()
            assertThrows(NotABackupException::class.java) { BackupFile.open(file, PASSWORD) }
        }
    }

    private companion object {
        const val PASSWORD = "test password 1"
        const val TEXT = "TEST DATA: Orla Testwell likes tea ☕"
    }
}
