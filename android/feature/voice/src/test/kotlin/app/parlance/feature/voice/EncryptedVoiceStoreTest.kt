package app.parlance.feature.voice

import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.voice.VoiceStyleAnalyzer
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Encrypted style store and [VoiceStyleRepository] tests (issue #142).
 * TEST DATA throughout; an in-memory AES-256 key stands in for Android Keystore on the JVM while
 * exercising the exact same wrapping, AES-256-GCM encryption, and atomic file format as on the phone.
 */
class EncryptedVoiceStoreTest {
    private val folder = Files.createTempDirectory("voice-store-test").toFile()
    private val file = File(folder, VOICE_FILE_NAME)
    private var keystoreKey: SecretKey? = null
    private var keyAsked = 0
    private var keyDeleted = 0

    private fun wrapper() = AesGcmKeyWrapper(
        purpose = VOICE_KEY_PURPOSE,
        keyForWrapping = {
            keyAsked++
            keystoreKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { keystoreKey = it }
        },
        keyForUnwrapping = {
            keyAsked++
            keystoreKey
        },
    )

    private fun store() = EncryptedVoiceStore(
        folder = { folder },
        wrapper = wrapper(),
        deleteKey = {
            keyDeleted++
            keystoreKey = null
        },
        io = Dispatchers.Unconfined,
    )

    private fun repository() = VoiceStyleRepository(store())

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    @Test
    fun backupPartUsesTheEncryptedStoreAndRespectsReplace() = runBlocking {
        val source = repository()
        val part = WritingStylesBackupModule.part(source)
        val original = StoredVoiceLibrary(paused = true)
        assertTrue(source.save(original))
        val bytes = checkNotNull(part.export())
        assertFalse(part.restore(bytes))
        assertTrue(source.save(StoredVoiceLibrary()))
        assertTrue(part.restore(bytes))
        assertEquals(original, source.load())
    }

    @Test
    fun emptyStoreReturnsEmptyLibraryWithoutTouchingKeystore() = runBlocking {
        assertEquals(StoredVoiceLibrary(), store().load())
        assertEquals(0, keyAsked)
        assertNull(repository().guidance())
    }

    @Test
    fun savedProfileReadsBackEncryptedAndContainsZeroMessageText() = runBlocking {
        // TEST DATA with distinctive secret phrases that must NEVER appear in disk bytes or decrypted JSON.
        val messages = listOf(
            "hey zebra-telescope-4821 are you coming tonight haha 😂",
            "hey obsidian-harbor-9932 let me know when you land haha 😂",
            "hey velvet-lantern-7710 grab tacos after work haha 😂",
            "hey copper-compass-3304 sounds great to me haha 😂",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages, context = VoicePresets.DATING_KEY)
        val style = StoredVoiceStyle(
            key = VoicePresets.DATING_KEY,
            label = VoicePresets.DATING_LABEL,
            profile = StoredStyleProfile.from(profile),
            suppressedTraits = setOf(VoiceTraitKey.EXCLAMATIONS),
        )
        val library = StoredVoiceLibrary(
            paused = false,
            activeStyleKey = VoicePresets.DATING_KEY,
            styles = listOf(style),
        )

        assertTrue(store().save(library))
        assertEquals(library, store().load())
        assertEquals(listOf(VOICE_FILE_NAME), folder.list()!!.toList())

        val encryptedBytes = file.readBytes()
        val plaintextJson = decryptRawPayload(encryptedBytes)

        val forbidden = listOf(
            "zebra-telescope-4821",
            "obsidian-harbor-9932",
            "velvet-lantern-7710",
            "copper-compass-3304",
            "grab tacos",
            "when you land",
        )
        for (secret in forbidden) {
            assertFalse("Raw encrypted file must not contain [$secret]", encryptedBytes.containsBytes(secret.toByteArray()))
            assertFalse("Decrypted stored profile must not contain [$secret]", plaintextJson.contains(secret))
        }
        // Even profile metadata is encrypted on disk (not readable in ciphertext).
        assertFalse("Ciphertext must not expose JSON keys", encryptedBytes.containsBytes("suppressedTraits".toByteArray()))
    }

    @Test
    fun lostKeystoreKeyMakesFileUnreadableAndLeavesItUntouched() = runBlocking {
        val library = sampleLibrary()
        assertTrue(store().save(library))
        val savedBytes = file.readBytes()

        keystoreKey = null
        assertNull(store().load())
        assertNull(repository().guidance())
        assertArrayEquals(savedBytes, file.readBytes())
    }

    @Test
    fun damagedOrTruncatedFileReturnsNull() = runBlocking {
        assertTrue(store().save(sampleLibrary()))
        val valid = file.readBytes()
        val flipped = valid.copyOf().also { it[it.size - 10] = (it[it.size - 10].toInt() xor 0xFF).toByte() }

        for (bad in listOf(ByteArray(0), byteArrayOf(1), byteArrayOf(2, 1, 0), valid.copyOf(24), valid.copyOf(valid.size - 1), flipped)) {
            file.writeBytes(bad)
            assertNull(store().load())
        }
    }

    @Test
    fun deleteAllRemovesFileAndDeletesWrappingKey() = runBlocking {
        assertTrue(store().save(sampleLibrary()))
        assertTrue(file.exists())

        assertTrue(store().deleteAll())
        assertFalse(file.exists())
        assertEquals(1, keyDeleted)
        assertNull(keystoreKey)
        assertEquals(StoredVoiceLibrary(), store().load())
    }

    @Test
    fun guidanceRespectsActiveStyleContextOverridePauseAndRemovedTraits() = runBlocking {
        val datingProfile = VoiceStyleAnalyzer.analyze(
            listOf("hey wanna grab coffee haha 😂", "hey sounds fun haha 😂", "hey see you soon haha 😂", "hey cant wait haha 😂"),
            context = VoicePresets.DATING_KEY,
        )
        val friendsProfile = VoiceStyleAnalyzer.analyze(
            listOf(
                "Good morning, let us plan the hike for Saturday.",
                "Please bring water and extra snacks for the trail.",
                "We should meet at the north trailhead at eight.",
                "Thank you for organizing the carpool this week.",
            ),
            context = VoicePresets.FRIENDS_KEY,
        )
        val library = StoredVoiceLibrary(
            paused = false,
            activeStyleKey = VoicePresets.DATING_KEY,
            styles = listOf(
                StoredVoiceStyle(VoicePresets.DATING_KEY, VoicePresets.DATING_LABEL, StoredStyleProfile.from(datingProfile)),
                StoredVoiceStyle(VoicePresets.FRIENDS_KEY, VoicePresets.FRIENDS_LABEL, StoredStyleProfile.from(friendsProfile)),
            ),
        )
        assertTrue(repository().save(library))

        val defaultGuidance = repository().guidance()
        assertNotNull(defaultGuidance)
        assertTrue(defaultGuidance!!.contains("lowercase"))

        val friendsGuidance = repository().guidance(VoicePresets.FRIENDS_KEY)
        assertNotNull(friendsGuidance)
        assertTrue(friendsGuidance!!.contains("period"))
        assertFalse(friendsGuidance.contains("lowercase"))

        // Removing the LOWERCASE trait removes it from guidance().
        val withoutLowercase = library.copy(
            styles = library.styles.map {
                if (it.key == VoicePresets.DATING_KEY) it.copy(suppressedTraits = setOf(VoiceTraitKey.LOWERCASE)) else it
            },
        )
        assertTrue(repository().save(withoutLowercase))
        val updatedGuidance = repository().guidance(VoicePresets.DATING_KEY)
        assertNotNull(updatedGuidance)
        assertFalse("Removed trait must not appear in guidance: $updatedGuidance", updatedGuidance!!.contains("lowercase"))

        // Pausing turns guidance() off cleanly.
        assertTrue(repository().save(withoutLowercase.copy(paused = true)))
        assertNull(repository().guidance())
        assertNull(repository().guidance(VoicePresets.FRIENDS_KEY))
    }

    private fun sampleLibrary(): StoredVoiceLibrary {
        val profile = VoiceStyleAnalyzer.analyze(
            listOf("hey how are you", "hey doing great", "hey see you tonight"),
            context = VoicePresets.DATING_KEY,
        )
        return StoredVoiceLibrary(
            activeStyleKey = VoicePresets.DATING_KEY,
            styles = listOf(
                StoredVoiceStyle(VoicePresets.DATING_KEY, VoicePresets.DATING_LABEL, StoredStyleProfile.from(profile)),
            ),
        )
    }

    private fun decryptRawPayload(stored: ByteArray): String {
        val bodyStart = 2 + (stored[1].toInt() and 0xFF)
        val dataKey = wrapper().unwrap(stored.copyOfRange(2, bodyStart))
        val cipher = AesGcmKeyWrapper(
            purpose = "parlance.voice.state.v1",
            keyForWrapping = { SecretKeySpec(dataKey, "AES") },
            keyForUnwrapping = { SecretKeySpec(dataKey, "AES") },
        )
        return cipher.unwrap(stored.copyOfRange(bodyStart, stored.size)).decodeToString()
    }

    private fun ByteArray.containsBytes(needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > size) return false
        outer@ for (i in 0..size - needle.size) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
