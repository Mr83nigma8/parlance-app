package app.parlance.core.security

import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST ONLY: an ordinary in-memory AES-256 key, standing in for the Android Keystore key, which
 * can't run on the JVM. The wrapping code is the same as on the phone.
 */
private fun fakeKeystoreKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

private const val PURPOSE = "parlance.test.secret.v1"

private fun wrapperFor(key: SecretKey, purpose: String = PURPOSE): AesGcmKeyWrapper =
    AesGcmKeyWrapper(purpose, keyForWrapping = { key }, keyForUnwrapping = { key })

private fun ByteArray.contains(part: ByteArray): Boolean =
    (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }

private fun failureOf(block: () -> Unit): Throwable? = runCatching(block).exceptionOrNull()

class AesGcmKeyWrapperTest {
    private val key = fakeKeystoreKey()
    private val wrapper = wrapperFor(key)
    private val secret = ByteArray(32) { (it * 7 + 3).toByte() }

    @Test
    fun unwrapsWhatItWrapped() {
        assertArrayEquals(secret, wrapper.unwrap(wrapper.wrap(secret)))
    }

    @Test
    fun theWrappedFormHidesTheSecretAndIsNeverTheSameTwice() {
        val first = wrapper.wrap(secret)
        val second = wrapper.wrap(secret)
        assertFalse(first.contentEquals(second))
        assertFalse(first.contains(secret))
        // Length of the IV, a 12-byte IV, the 32-byte secret and a 16-byte tag.
        assertEquals(1 + 12 + 32 + 16, first.size)
    }

    @Test
    fun anyChangedByteIsDetected() {
        val wrapped = wrapper.wrap(secret)
        for (index in wrapped.indices) {
            val damaged = wrapped.copyOf()
            damaged[index] = (damaged[index].toInt() xor 0x01).toByte()
            assertTrue("byte $index", failureOf { wrapper.unwrap(damaged) } is GeneralSecurityException)
        }
    }

    @Test
    fun anotherKeyCantUnwrap() {
        val other = wrapperFor(fakeKeystoreKey())
        assertTrue(failureOf { other.unwrap(wrapper.wrap(secret)) } is GeneralSecurityException)
    }

    @Test
    fun aSecretWrappedForAnotherPurposeIsRefused() {
        val foreign = wrapperFor(key, purpose = "parlance.test.other-secret.v1").wrap(secret)
        assertTrue(failureOf { wrapper.unwrap(foreign) } is GeneralSecurityException)
    }

    @Test
    fun aMissingKeystoreKeyIsReportedAsGone() {
        val wrapped = wrapper.wrap(secret)
        val keyGone = AesGcmKeyWrapper(PURPOSE, keyForWrapping = { key }, keyForUnwrapping = { null })
        assertTrue(failureOf { keyGone.unwrap(wrapped) } is WrappingKeyUnavailableException)
    }

    @Test
    fun malformedInputIsRefused() {
        listOf(ByteArray(0), byteArrayOf(12), byteArrayOf(12) + ByteArray(20), byteArrayOf(40) + ByteArray(60))
            .forEach { input -> assertTrue(failureOf { wrapper.unwrap(input) } is GeneralSecurityException) }
    }

    @Test
    fun aPurposeMustBeAPrintableName() {
        listOf("", "two words", "naïve").forEach { purpose ->
            assertTrue(purpose, failureOf { wrapperFor(key, purpose) } is IllegalArgumentException)
        }
    }
}
