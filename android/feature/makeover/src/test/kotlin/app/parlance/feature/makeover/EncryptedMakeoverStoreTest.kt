package app.parlance.feature.makeover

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
 * Unit tests for [EncryptedMakeoverStore] using an in-memory AES key in place of Android Keystore.
 * Android Keystore itself is Awaiting physical-device verification. TEST DATA throughout.
 */
class EncryptedMakeoverStoreTest {

    private lateinit var folder: File
    private var key: SecretKey? = null
    private var keyRequests = 0
    private var deleteCalls = 0

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("makeover-store-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun store(wrapper: KeyWrapper = memoryWrapper()): EncryptedMakeoverStore =
        EncryptedMakeoverStore(
            folder = { folder },
            wrapper = wrapper,
            deleteKey = {
                deleteCalls++
                key = null
            },
            io = Dispatchers.Unconfined,
        )

    private fun memoryWrapper(): KeyWrapper = AesGcmKeyWrapper(
        purpose = MAKEOVER_KEY_PURPOSE,
        keyForWrapping = {
            keyRequests++
            key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
        },
        keyForUnwrapping = {
            keyRequests++
            key
        },
    )

    private fun sampleState(): StoredMakeoverState = StoredMakeoverState(
        draft = StoredMakeoverDraft(
            appPreset = MakeoverAppPreset.HINGE,
            bioText = "Weekend trail runner baking sourdough in Harbor Town (TEST DATA).",
            prompts = listOf(StoredPromptEntry("p1", "Best Sunday", "Farmers market and coffee.")),
        ),
        snapshots = listOf(
            SavedMakeoverSnapshot(
                id = "s1",
                label = "First check (TEST DATA)",
                savedDate = "2026-12-20",
                appName = "Hinge",
                reportJson = MakeoverEngineBridge.evaluate(
                    StoredMakeoverDraft(bioText = "Weekend trail runner baking sourdough."),
                ).report.toJson(),
            ),
        ),
    )

    @Test
    fun backupRestoresReportsWithoutTheOriginalDraft() = runTest {
        val store = store()
        val part = ReportsBackupModule.part(store)
        val original = sampleState()
        assertTrue(store.save(original))
        val bytes = checkNotNull(part.export())
        assertFalse(bytes.decodeToString().contains("Harbor Town"))
        val local = StoredMakeoverState(draft = StoredMakeoverDraft(bioText = "TEST DATA local"))
        assertTrue(store.save(local))
        assertTrue(part.restore(bytes))
        assertEquals(local.copy(snapshots = original.snapshots), store.load())
    }

    @Test
    fun missingFileReturnsEmptyStateWithoutTouchingKeystore() = runTest {
        assertEquals(StoredMakeoverState(), store().load())
        assertEquals(0, keyRequests)
    }

    @Test
    fun roundTripEncryptsPersonalTextAndRestoresSnapshots() = runTest {
        val original = sampleState()
        assertTrue(store().save(original))

        val savedFile = File(folder, MAKEOVER_FILE_NAME)
        assertTrue(savedFile.exists())
        val raw = savedFile.readBytes().decodeToString()
        assertFalse(raw.contains("Harbor Town"))
        assertFalse(raw.contains("Farmers market"))

        assertEquals(original, store().load())
    }

    @Test
    fun lostKeyOrTamperedFileReturnsNullWithoutOverwriting() = runTest {
        val s = store()
        assertTrue(s.save(sampleState()))
        val savedFile = File(folder, MAKEOVER_FILE_NAME)
        val originalBytes = savedFile.readBytes()

        key = null
        assertNull(s.load())
        assertEquals(originalBytes.toList(), savedFile.readBytes().toList())

        savedFile.writeBytes(byteArrayOf(1, 2, 3))
        assertNull(s.load())
        assertTrue(savedFile.exists())
    }

    @Test
    fun linkageErrorIsCaughtSafely() = runTest {
        val broken = object : KeyWrapper {
            override fun wrap(plain: ByteArray): ByteArray = throw UnsatisfiedLinkError("native error")
            override fun unwrap(wrapped: ByteArray): ByteArray = throw UnsatisfiedLinkError("native error")
        }
        val s = EncryptedMakeoverStore(
            folder = { folder },
            wrapper = broken,
            deleteKey = { throw UnsatisfiedLinkError("native error") },
            io = Dispatchers.Unconfined,
        )
        assertFalse(s.save(sampleState()))
        File(folder, MAKEOVER_FILE_NAME).writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        assertNull(s.load())
        assertTrue(s.deleteAll())
        assertFalse(File(folder, MAKEOVER_FILE_NAME).exists())
    }

    @Test
    fun deleteAllRemovesFileAndKeystoreKey() = runTest {
        val s = store()
        assertTrue(s.save(sampleState()))
        assertNotNull(key)
        assertTrue(s.deleteAll())
        assertFalse(File(folder, MAKEOVER_FILE_NAME).exists())
        assertNull(key)
        assertEquals(1, deleteCalls)
    }
}
