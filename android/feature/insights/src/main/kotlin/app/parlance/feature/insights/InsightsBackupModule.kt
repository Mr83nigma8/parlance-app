package app.parlance.feature.insights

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
internal object InsightsBackupModule {
    @Provides
    @IntoSet
    fun part(store: InsightsStore): BackupPart = StoredPart<StoredInsightsState>(
        id = "insights",
        read = store::load,
        empty = { it.versions.isEmpty() && it.results.isEmpty() },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<StoredInsightsState>(it) },
        save = store::save,
    )
}
