package app.parlance.core.vault.db

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteDriver
import app.parlance.core.vault.db.entity.ChannelLinkEntity
import app.parlance.core.vault.db.entity.ConnectionEntity
import app.parlance.core.vault.db.entity.FactEntity
import app.parlance.core.vault.db.entity.SessionEntity
import java.io.File

/**
 * The vault's tables. Schema export is off for version 1: the version 1 schema can be rebuilt
 * from this commit, and export starts with the first schema change (docs/DECISIONS.md).
 */
@Database(
    entities = [ConnectionEntity::class, ChannelLinkEntity::class, FactEntity::class, SessionEntity::class],
    version = 1,
    exportSchema = false,
)
internal abstract class VaultDatabase : RoomDatabase() {
    abstract fun connectionDao(): ConnectionDao

    abstract fun channelLinkDao(): ChannelLinkDao

    abstract fun factDao(): FactDao

    abstract fun sessionDao(): SessionDao
}

/**
 * Builds the vault database in [file] on [driver]: SQLCipher on the phone, or plain SQLite in JVM
 * tests. The database is opened on first use.
 */
internal fun buildVaultDatabase(context: Context, file: File, driver: SQLiteDriver): VaultDatabase {
    file.parentFile?.mkdirs()
    return Room.databaseBuilder(context, VaultDatabase::class.java, file.absolutePath)
        .setDriver(driver)
        .build()
}
