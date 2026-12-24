package app.parlance.feature.dates

import app.parlance.core.backupparts.BackupPart
import app.parlance.core.backupparts.StoredPart
import app.parlance.core.backupparts.restoredKeys
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
internal object DateIdeasBackupModule {
    @Provides
    @IntoSet
    fun part(store: IdeaStore): BackupPart = StoredPart<Book>(
        id = "dates",
        read = store::forBackup,
        empty = { it.lists.isEmpty() },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<Book>(it) },
        save = store::restore,
        remap = { book, ids -> Book(book.lists.restoredKeys(ids, general = "")) },
    )
}
