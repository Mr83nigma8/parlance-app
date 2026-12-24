package app.parlance.feature.keepintouch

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
internal object KeepInTouchBackupModule {
    @Provides
    @IntoSet
    fun part(store: KeepInTouchStore): BackupPart = StoredPart<Tracker>(
        id = "keepintouch",
        read = store::load,
        empty = { it.turns.isEmpty() },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<Tracker>(it) },
        save = { tracker ->
            store.update { tracker }
            true
        },
        remap = { tracker, ids ->
            tracker.copy(
                turns = tracker.turns.restoredKeys(ids),
                shown = tracker.shown.mapNotNullTo(mutableSetOf()) { ids[it] },
            )
        },
    )
}
