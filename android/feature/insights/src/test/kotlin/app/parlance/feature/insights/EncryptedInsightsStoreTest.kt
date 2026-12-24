package app.parlance.feature.insights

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
 * Unit tests for [EncryptedInsightsStore] using an in-memory AES wrapping key in place of Android
 * Keystore. Android Keystore itself is Awaiting physical-device verification. TEST DATA throughout.
 */
class EncryptedInsightsStoreTest {

    private lateinit var folder: File
    private var key: SecretKey? = null
    private var keyRequests = 0
    private var deleteCalls = 0

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("insights-store-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun store(wrapper: KeyWrapper = memoryWrapper()): EncryptedInsightsStore =
        EncryptedInsightsStore(
            folder = { folder },
            wrapper = wrapper,
            deleteKey = {
                deleteCalls++
                key = null
            },
            io = Dispatchers.Unconfined,
        )

    private fun memoryWrapper(): KeyWrapper = AesGcmKeyWrapper(
        purpose = INSIGHTS_KEY_PURPOSE,
        keyForWrapping = {
            keyRequests++
            key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
        },
        keyForUnwrapping = {
            keyRequests++
            key
        },
    )

    private fun sampleState(): StoredInsightsState = StoredInsightsState(
        versions = listOf(
            StoredVersion(
                id = "v-test-1",
                kind = StoredAssetKind.PHOTO_SET,
                label = "Harbor sunset set (TEST DATA)",
                platform = "Hinge",
                createdDate = "2026-11-01",
                livePeriods = listOf(
                    StoredLivePeriod(
                        id = "p-test-1",
                        startDate = "2026-11-01",
                        endDate = "2026-11-10",
                        source = StoredProvenance.ACTUAL,
                    ),
                ),
            ),
        ),
        results = listOf(
            StoredResultEntry(
                id = "r-test-1",
                versionId = "v-test-1",
                fromDate = "2026-11-01",
                untilDate = "2026-11-10",
                source = StoredProvenance.USER_REPORTED,
                counts = mapOf(
                    StoredMetric.LIKES to 25L,
                    StoredMetric.MATCHES to 0L,
                ),
            ),
        ),
    )

    @Test
    fun backupPartUsesTheEncryptedStoreAndRespectsReplace() = runTest {
        val source = store()
        val part = InsightsBackupModule.part(source)
        val original = sampleState()
        assertTrue(source.save(original))
        val bytes = checkNotNull(part.export())
        assertFalse(part.restore(bytes))
        assertTrue(source.save(StoredInsightsState()))
        assertTrue(part.restore(bytes))
        assertEquals(original, source.load())
    }

    @Test
    fun missingFileReturnsEmptyStateWithoutTouchingKeystore() = runTest {
        val loaded = store().load()
        assertEquals(StoredInsightsState(), loaded)
        assertEquals(0, keyRequests)
    }

    @Test
    fun roundTripEncryptsContentsAndPreservesExplicitZeros() = runTest {
        val original = sampleState()
        assertTrue(store().save(original))

        val savedFile = File(folder, INSIGHTS_FILE_NAME)
        assertTrue(savedFile.exists())
        val raw = savedFile.readBytes().decodeToString()
        assertFalse(raw.contains("Harbor sunset set"))
        assertFalse(raw.contains("Hinge"))

        val reloaded = store().load()
        assertEquals(original, reloaded)
        assertEquals(0L, reloaded!!.results.single().counts[StoredMetric.MATCHES])
    }

    @Test
    fun missingWrappingKeyReturnsNullWithoutOverwritingFile() = runTest {
        val s = store()
        assertTrue(s.save(sampleState()))
        val savedFile = File(folder, INSIGHTS_FILE_NAME)
        val originalBytes = savedFile.readBytes()

        key = null
        assertNull(s.load())
        assertTrue(savedFile.exists())
        assertEquals(originalBytes.toList(), savedFile.readBytes().toList())
    }

    @Test
    fun tamperedOrTruncatedFileReturnsNullAndStaysUntouched() = runTest {
        val s = store()
        assertTrue(s.save(sampleState()))
        val savedFile = File(folder, INSIGHTS_FILE_NAME)
        val corrupted = savedFile.readBytes().also { bytes ->
            bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0xFF).toByte()
        }
        savedFile.writeBytes(corrupted)
        assertNull(s.load())
        assertTrue(savedFile.exists())

        savedFile.writeBytes(byteArrayOf(1))
        assertNull(s.load())
        assertTrue(savedFile.exists())
    }

    @Test
    fun linkageErrorIsCaughtSafelyOnLoadSaveAndDeleteAll() = runTest {
        val brokenWrapper = object : KeyWrapper {
            override fun wrap(keyBytes: ByteArray): ByteArray = throw UnsatisfiedLinkError("test native error")
            override fun unwrap(wrapped: ByteArray): ByteArray = throw UnsatisfiedLinkError("test native error")
        }
        val failingKeyStore = EncryptedInsightsStore(
            folder = { folder },
            wrapper = brokenWrapper,
            deleteKey = { throw UnsatisfiedLinkError("test native error") },
            io = Dispatchers.Unconfined,
        )

        assertFalse(failingKeyStore.save(sampleState()))
        File(folder, INSIGHTS_FILE_NAME).writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        assertNull(failingKeyStore.load())
        assertTrue(failingKeyStore.deleteAll())
        assertFalse(File(folder, INSIGHTS_FILE_NAME).exists())
    }

    @Test
    fun deleteAllRemovesEncryptedFileAndKeystoreKey() = runTest {
        val s = store()
        assertTrue(s.save(sampleState()))
        val savedFile = File(folder, INSIGHTS_FILE_NAME)
        assertTrue(savedFile.exists())
        assertNotNull(key)

        assertTrue(s.deleteAll())
        assertFalse(savedFile.exists())
        assertNull(key)
        assertEquals(1, deleteCalls)
        assertEquals(StoredInsightsState(), s.load())
    }
}
