package app.parlance.feature.topics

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
internal object TopicMarksBackupModule {
    @Provides
    @IntoSet
    fun part(store: TopicsStore): BackupPart = StoredPart<StoredTopicsMarks>(
        id = "topics",
        read = store::load,
        empty = { it.savedByKey.isEmpty() && it.usedByKey.isEmpty() },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<StoredTopicsMarks>(it) },
        save = store::save,
        remap = { marks, ids ->
            StoredTopicsMarks(
                marks.savedByKey.restoredKeys(ids, StoredTopicsMarks.GENERAL_KEY),
                marks.usedByKey.restoredKeys(ids, StoredTopicsMarks.GENERAL_KEY),
            )
        },
    )
}
