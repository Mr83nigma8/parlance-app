package app.parlance.core.vault

import android.content.Context
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.AndroidKeystoreKey
import app.parlance.core.vault.db.VaultDatabase
import app.parlance.core.vault.db.buildVaultDatabase
import app.parlance.core.vault.key.DATABASE_KEY_PURPOSE
import app.parlance.core.vault.key.DATABASE_KEY_WRAPPER_ALIAS
import app.parlance.core.vault.key.DatabaseKeyProvider
import app.parlance.core.vault.key.SqlCipherKeys
import app.parlance.core.vault.key.WrappedKeyFile
import java.io.File
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.zetetic.database.Logger
import net.zetetic.database.NoopTarget
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver

/** The vault database's file, in the app's private databases folder. */
internal const val DATABASE_FILE_NAME = "parlance-vault.db"

/** The wrapped database key's file, in the app's private no-backup folder. */
internal const val KEY_FILE_NAME = "parlance-vault-key.bin"

/**
 * The vault the app uses: SQLCipher, keyed by a random key that an Android Keystore key wraps.
 * Making it does no work; the database opens on first use, off the main thread.
 *
 * Awaiting physical-device verification: SQLCipher's native library and the Keystore only run on
 * the phone, so CI tests the same vault logic on an unencrypted test database.
 */
internal fun encryptedConnectionVault(context: Context): ConnectionVault {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, DATABASE_KEY_WRAPPER_ALIAS)
    val keys = WrappedKeyFile(
        file = File(appContext.noBackupFilesDir, KEY_FILE_NAME),
        wrapper = AesGcmKeyWrapper(
            purpose = DATABASE_KEY_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
    )
    return RoomConnectionVault(
        openDatabase = { withContext(Dispatchers.IO) { openEncryptedDatabase(appContext, keys) } },
        clock = Clock.systemUTC(),
    )
}

private fun openEncryptedDatabase(context: Context, keys: DatabaseKeyProvider): VaultDatabase {
    // SQLCipher's own logging is switched off: nothing about the vault goes to the system log.
    Logger.setTarget(NoopTarget())
    System.loadLibrary("sqlcipher")
    val file = context.getDatabasePath(DATABASE_FILE_NAME)
    val key = keys.databaseKey(databaseExists = file.exists())
    val passphrase = try {
        SqlCipherKeys.rawKeyPassphrase(key)
    } finally {
        key.fill(0)
    }
    // The driver keeps the passphrase to open more connections, and the vault stays open for as
    // long as the app runs, so the passphrase stays in memory until then.
    val driver = SQLCipherDriver(passphrase, null, null, true)
    return buildVaultDatabase(context, file, driver)
}
