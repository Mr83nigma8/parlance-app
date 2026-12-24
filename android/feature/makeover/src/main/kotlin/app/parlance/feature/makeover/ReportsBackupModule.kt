package app.parlance.feature.makeover

import app.parlance.core.backupparts.BackupPart
import app.parlance.core.backupparts.StoredPart
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Module
@InstallIn(SingletonComponent::class)
internal object ReportsBackupModule {
    @Provides
    @IntoSet
    fun part(store: MakeoverStore): BackupPart = StoredPart<List<SavedMakeoverSnapshot>>(
        id = "makeover",
        read = { store.load()?.snapshots },
        empty = { it.isEmpty() },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<List<SavedMakeoverSnapshot>>(it) },
        save = { reports -> store.save(checkNotNull(store.load()).copy(snapshots = reports)) },
    )
}
