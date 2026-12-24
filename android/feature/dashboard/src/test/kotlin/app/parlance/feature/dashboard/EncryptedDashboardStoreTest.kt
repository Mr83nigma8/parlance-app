package app.parlance.feature.dashboard

import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The encrypted file. TEST ONLY: an ordinary in-memory AES key stands in for the Android Keystore
 * key; the wrapping and file code is the same as on the phone.
 */
class EncryptedDashboardStoreTest {
    private val folder = Files.createTempDirectory("dashboard-test").toFile()
    private val file = File(folder, DASHBOARD_FILE_NAME)
    private var keystoreKey: SecretKey? = null
    private var keyAsked = 0

    private fun store() = EncryptedDashboardStore(
        folder = { folder },
        wrapper = AesGcmKeyWrapper(
            purpose = DASHBOARD_KEY_PURPOSE,
            keyForWrapping = {
                keyAsked++
                keystoreKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { keystoreKey = it }
            },
            keyForUnwrapping = {
                keyAsked++
                keystoreKey
            },
        ),
        io = Dispatchers.Unconfined,
    )

    private fun load() = runBlocking { store().load() }

    private fun save(state: DashboardState) = runBlocking { store().save(state) }

    private val full = DashboardState(
        reminders = List(MAX_REMINDERS) { StoredReminder("id-$it", "person-$it", "TEST bring the kite ".repeat(10), "2026-12-24T09:00") },
        notificationsOn = true,
        holidays = setOf("EASTER"),
        mutedPeople = setOf("person-1"),
        shownDays = mapOf("birthday:person-1" to 20_000L),
        snoozedDays = mapOf("birthday:person-1" to SnoozedDay(5L, 20_000L)),
    )

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    @Test
    fun nothingSavedIsAnEmptyStateWithoutTouchingTheKeystore() {
        assertEquals(DashboardState(), load())
        assertEquals(0, keyAsked)
    }

    @Test
    fun aFullStateReadsBackAndIsStoredOnlyEncrypted() {
        assertTrue(save(full))
        assertEquals(full, load())
        val bytes = file.readBytes()
        for (text in listOf("bring the kite", "person-1", "EASTER")) assertFalse(text, bytes.containsSequence(text.toByteArray()))
        assertEquals(listOf(DASHBOARD_FILE_NAME), folder.list()!!.toList())
    }

    @Test
    fun withoutItsKeyTheFileIsUnreadableAndKept() {
        save(full)
        val saved = file.readBytes()
        keystoreKey = null
        assertNull(load())
        assertArrayEquals(saved, file.readBytes())
    }

    @Test
    fun aDamagedFileIsUnreadable() {
        save(full)
        val saved = file.readBytes()
        val changed = saved.copyOf().also { it[it.size - 20] = (it[it.size - 20] + 1).toByte() }
        for (bytes in listOf(ByteArray(0), byteArrayOf(1), byteArrayOf(9, 1, 2), saved.copyOf(40), saved.copyOf(saved.size - 1), changed)) {
            file.writeBytes(bytes)
            assertNull(load())
        }
    }
}
