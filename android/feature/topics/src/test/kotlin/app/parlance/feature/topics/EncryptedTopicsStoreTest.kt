package app.parlance.feature.topics

import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.KeyWrapper
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [EncryptedTopicsStore] using an in-memory AES key in place of Android Keystore.
 * Android Keystore itself is Awaiting physical-device verification. TEST DATA throughout.
 */
class EncryptedTopicsStoreTest {

    private lateinit var folder: File
    private var key: SecretKey? = null
    private var keyRequests = 0
    private var deleteCalls = 0

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("topics-store-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun store(wrapper: KeyWrapper = memoryWrapper()): EncryptedTopicsStore =
        EncryptedTopicsStore(
            folder = { folder },
            wrapper = wrapper,
            deleteKey = {
                deleteCalls++
                key = null
            },
            io = Dispatchers.Unconfined,
        )

    private fun memoryWrapper(): KeyWrapper = AesGcmKeyWrapper(
        purpose = TOPICS_KEY_PURPOSE,
        keyForWrapping = {
            keyRequests++
            key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
        },
        keyForUnwrapping = {
            keyRequests++
            key
        },
    )

    @Test
    fun backupRekeysBothBucketsAndDropsMissingIds() = runTest {
        val store = store()
        val part = TopicMarksBackupModule.part(store)
        val marks = mapOf("general" to setOf("a"), "old" to setOf("b"), "lost" to setOf("c"))
        assertTrue(store.save(StoredTopicsMarks(marks, marks)))
        val bytes = checkNotNull(part.export())
        assertTrue(part.restore(bytes, mapOf("old" to "fresh"), replace = true))
        val expected = mapOf("general" to setOf("a"), "fresh" to setOf("b"))
        assertEquals(StoredTopicsMarks(expected, expected), store.load())
    }

    @Test
    fun missingFileReturnsEmptyMarksWithoutTouchingKeystore() = runTest {
        assertEquals(StoredTopicsMarks(), store().load())
        assertEquals(0, keyRequests)
    }

    @Test
    fun roundTripEncryptsMarksAndHidesIdsOnDisk() = runTest {
        val marks = StoredTopicsMarks(
            savedByKey = mapOf("conn-opaque-1" to setOf("food-01")),
            usedByKey = mapOf("conn-opaque-1" to setOf("music-02")),
        )
        assertTrue(store().save(marks))

        val savedFile = File(folder, TOPICS_FILE_NAME)
        val raw = savedFile.readBytes().decodeToString()
        assertFalse(raw.contains("conn-opaque-1"))
        assertFalse(raw.contains("food-01"))

        assertEquals(marks, store().load())
    }

    @Test
    fun lostKeyTamperingAndLinkageErrorStaySafeWithoutOverwriting() = runTest {
        val s = store()
        assertTrue(s.save(StoredTopicsMarks(usedByKey = mapOf("general" to setOf("food-01")))))
        val savedFile = File(folder, TOPICS_FILE_NAME)
        val bytes = savedFile.readBytes()

        key = null
        assertNull(s.load())
        assertEquals(bytes.toList(), savedFile.readBytes().toList())

        val broken = EncryptedTopicsStore(
            folder = { folder },
            wrapper = object : KeyWrapper {
                override fun wrap(plain: ByteArray): ByteArray = throw UnsatisfiedLinkError("native error")
                override fun unwrap(wrapped: ByteArray): ByteArray = throw UnsatisfiedLinkError("native error")
            },
            deleteKey = { throw UnsatisfiedLinkError("native error") },
            io = Dispatchers.Unconfined,
        )
        assertFalse(broken.save(StoredTopicsMarks()))
        assertNull(broken.load())
        assertTrue(broken.deleteAll())
        assertFalse(savedFile.exists())
    }

    @Test
    fun deleteAllRemovesFileAndKeystoreKey() = runTest {
        val s = store()
        assertTrue(s.save(StoredTopicsMarks(savedByKey = mapOf("general" to setOf("food-01")))))
        assertNotNull(key)
        assertTrue(s.deleteAll())
        assertFalse(File(folder, TOPICS_FILE_NAME).exists())
        assertNull(key)
        assertEquals(1, deleteCalls)
    }
}
