package app.parlance.feature.faceoff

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
internal object RankingsBackupModule {
    @Provides
    @IntoSet
    fun part(store: FaceOffStore): BackupPart = StoredPart<List<Ranking>>(
        id = "faceoff",
        read = store::rankingsForBackup,
        empty = { it.isEmpty() },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<List<Ranking>>(it) },
        save = { rankings ->
            for (rank in rankings) {
                require(rank.count in 3..20 && rank.order.all { it in 1..rank.count })
                require(rank.order.distinct().size == rank.order.size)
            }
            // Never bring along a round, a file reference or any photo.
            store.update { it.copy(rankings = rankings) }
            true
        },
    )
}
