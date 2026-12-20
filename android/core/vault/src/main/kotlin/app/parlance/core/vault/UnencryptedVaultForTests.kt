package app.parlance.core.vault

import android.content.Context
import androidx.sqlite.SQLiteDriver
import app.parlance.core.vault.db.buildVaultDatabase
import java.io.File
import java.time.Clock

/**
 * Marks [unencryptedVaultForTests] and [UnencryptedTestVault]. Using them needs an explicit
 * `@OptIn`, which only tests write: without one, the code doesn't compile.
 */
@RequiresOptIn(
    message = "TEST ONLY: this vault's database is not encrypted. The app's vault comes from VaultModule.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
annotation class UnencryptedVaultForTests

/**
 * TEST ONLY: the vault's real logic (wrong-person protection, proposals, deletion) on a database
 * that is NOT encrypted, for other modules' Robolectric tests, because SQLCipher's native library is
 * built for Android and can't load on the JVM. [driver] is the test's SQLite driver, such as
 * `AndroidSQLiteDriver`. The app's vault comes from [di.VaultModule] and is always encrypted.
 * Close it when the test ends, so none of its work carries over into the next test.
 */
@UnencryptedVaultForTests
fun unencryptedVaultForTests(
    context: Context,
    file: File,
    driver: SQLiteDriver,
    clock: Clock = Clock.systemUTC(),
): UnencryptedTestVault {
    val database = buildVaultDatabase(context.applicationContext, file, driver)
    return UnencryptedTestVault(RoomConnectionVault(openDatabase = { database }, clock = clock))
}

/** TEST ONLY: the vault from [unencryptedVaultForTests]. [close] closes its database. */
@UnencryptedVaultForTests
class UnencryptedTestVault internal constructor(
    private val vault: RoomConnectionVault,
) : ConnectionVault by vault, AutoCloseable {
    override fun close() {
        vault.close()
    }
}
