package app.parlance.feature.keyboardrules

import app.parlance.core.keyboardprefs.AppKeyboardMode
import app.parlance.core.keyboardprefs.FieldPolicyInput
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.keyboardprefs.KeyboardPolicyRules
import app.parlance.core.keyboardprefs.SensitiveAppCategory
import app.parlance.core.keyboardprefs.SensitiveFieldReason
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
 * Unit tests for [EncryptedKeyboardRulesStore] and public [KeyboardRules] repository.
 * Android Keystore itself is Awaiting physical-device verification. TEST DATA throughout.
 */
class EncryptedKeyboardRulesStoreTest {

    private lateinit var folder: File
    private var key: SecretKey? = null
    private var keyRequests = 0
    private var deleteCalls = 0

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("keyboardrules-store-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun store(wrapper: KeyWrapper = memoryWrapper()): EncryptedKeyboardRulesStore =
        EncryptedKeyboardRulesStore(
            folder = { folder },
            wrapper = wrapper,
            deleteKey = {
                deleteCalls++
                key = null
            },
            io = Dispatchers.Unconfined,
        )

    private fun memoryWrapper(): KeyWrapper = AesGcmKeyWrapper(
        purpose = KEYBOARD_RULES_KEY_PURPOSE,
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
    fun backupPartUsesTheEncryptedStoreAndRespectsReplace() = runTest {
        val source = KeyboardRulesRepository(store())
        val part = KeyboardRulesBackupModule.part(source)
        val original = KeyboardPolicyRules.EMPTY.setRule("com.example.notes", AppKeyboardMode.Blocked)
        assertTrue(source.save(original))
        val bytes = checkNotNull(part.export())
        assertFalse(part.restore(bytes))
        assertTrue(source.save(KeyboardPolicyRules.EMPTY))
        assertTrue(part.restore(bytes))
        assertEquals(original, source.load())
    }

    @Test
    fun missingFileReturnsEmptyWithoutTouchingKeystore() = runTest {
        assertEquals(KeyboardPolicyRules.EMPTY, store().load())
        assertEquals(0, keyRequests)
    }

    @Test
    fun roundTripEncryptsPackageNamesAndEvaluatesViaPublicKeyboardRules() = runTest {
        val repo: KeyboardRules = KeyboardRulesRepository(store()).also { r ->
            val saved = KeyboardPolicyRules.EMPTY
                .setRule("com.example.chatapp", AppKeyboardMode.VisitOnly)
                .setRule("com.example.notes", AppKeyboardMode.Blocked)
                .pauseFor("com.example.dating", nowEpochMillis = 1_000L, durationMillis = 3_600_000L)
            assertTrue(r.save(saved))
        }

        val savedFile = File(folder, KEYBOARD_RULES_FILE_NAME)
        val raw = savedFile.readBytes().decodeToString()
        assertFalse(raw.contains("com.example.chatapp"))
        assertFalse(raw.contains("com.example.notes"))

        assertEquals(
            KeyboardDecision.AllowInsert(visitOnly = true),
            repo.evaluate("com.example.chatapp", FieldPolicyInput(), nowEpochMillis = 2_000L),
        )
        assertEquals(
            KeyboardDecision.BlockedForApp,
            repo.evaluate("com.example.notes", FieldPolicyInput(), nowEpochMillis = 2_000L),
        )
        assertTrue(
            repo.evaluate("com.example.dating", FieldPolicyInput(), nowEpochMillis = 2_000L)
                is KeyboardDecision.PausedForApp,
        )
        // Sensitive fields are ALWAYS refused even for allowed apps
        assertEquals(
            KeyboardDecision.RefuseSensitiveField(SensitiveFieldReason.PASSWORD),
            repo.evaluate("com.example.chatapp", FieldPolicyInput(isPassword = true), nowEpochMillis = 2_000L),
        )
        // Sensitive banking app starts blocked by default
        assertEquals(
            KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.BANKING_AND_FINANCE),
            repo.evaluate("com.example.bank.mobile", FieldPolicyInput(), nowEpochMillis = 2_000L),
        )
    }

    @Test
    fun lostKeyOrLinkageErrorNeverOverwritesFileAndFallsBackConservatively() = runTest {
        val s = store()
        assertTrue(s.save(KeyboardPolicyRules.EMPTY.setRule("com.example.bank.mobile", AppKeyboardMode.Enabled)))
        val savedFile = File(folder, KEYBOARD_RULES_FILE_NAME)
        val originalBytes = savedFile.readBytes()

        key = null
        assertNull(s.load())
        assertEquals(originalBytes.toList(), savedFile.readBytes().toList())

        // Public KeyboardRules falls back conservatively to EMPTY when unreadable
        val repo: KeyboardRules = KeyboardRulesRepository(s)
        assertEquals(
            KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.BANKING_AND_FINANCE),
            repo.evaluate("com.example.bank.mobile", FieldPolicyInput(), nowEpochMillis = 100L),
        )

        val broken = EncryptedKeyboardRulesStore(
            folder = { folder },
            wrapper = object : KeyWrapper {
                override fun wrap(plain: ByteArray): ByteArray = throw UnsatisfiedLinkError("native error")
                override fun unwrap(wrapped: ByteArray): ByteArray = throw UnsatisfiedLinkError("native error")
            },
            deleteKey = { throw UnsatisfiedLinkError("native error") },
            io = Dispatchers.Unconfined,
        )
        assertFalse(broken.save(KeyboardPolicyRules.EMPTY))
        assertNull(broken.load())
        assertTrue(broken.deleteAll())
        assertFalse(savedFile.exists())
    }

    @Test
    fun deleteAllRemovesFileAndKeystoreKey() = runTest {
        val s = store()
        assertTrue(s.save(KeyboardPolicyRules.EMPTY.setRule("com.example.chatapp", AppKeyboardMode.Blocked)))
        assertNotNull(key)
        assertTrue(s.deleteAll())
        assertFalse(File(folder, KEYBOARD_RULES_FILE_NAME).exists())
        assertNull(key)
        assertEquals(1, deleteCalls)
    }
}
