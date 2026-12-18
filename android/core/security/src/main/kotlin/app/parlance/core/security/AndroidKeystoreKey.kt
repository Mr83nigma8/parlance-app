package app.parlance.core.security

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * An AES-256-GCM key made inside the Android Keystore and never exportable, so even Parlance can't
 * read it out. StrongBox (a separate security chip) holds it when the phone has one; otherwise the
 * phone's trusted execution environment does. It isn't tied to the screen lock yet
 * (docs/DECISIONS.md). Each use has its own [alias], so each secret has its own key.
 *
 * Awaiting physical-device verification: the Keystore can't run on the JVM, so tests use an
 * ordinary in-memory key in its place.
 */
class AndroidKeystoreKey(private val context: Context, private val alias: String) {

    /** The key, or null if it doesn't exist (for example after the app's data was cleared). */
    fun existing(): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    /** The key, made now if it doesn't exist yet. */
    @Synchronized
    fun existingOrNew(): SecretKey = existing() ?: create()

    /** Deletes the key, so nothing it wrapped can ever be unwrapped again. Does nothing if it's gone. */
    @Synchronized
    fun delete() {
        val keyStore = keyStore()
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun create(): SecretKey {
        val hasStrongBox = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (hasStrongBox) {
            try {
                return generate(strongBox = true)
            } catch (unavailable: StrongBoxUnavailableException) {
                // Fall through to the trusted execution environment.
            }
        }
        return generate(strongBox = false)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(KEY_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_BITS = 256
    }
}
