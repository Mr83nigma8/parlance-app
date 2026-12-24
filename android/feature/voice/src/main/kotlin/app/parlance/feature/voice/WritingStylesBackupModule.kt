package app.parlance.feature.voice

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
internal object WritingStylesBackupModule {
    @Provides
    @IntoSet
    fun part(store: VoiceStyleRepository): BackupPart = StoredPart<StoredVoiceLibrary>(
        id = "voice",
        read = store::load,
        empty = { it.styles.isEmpty() && !it.paused },
        encode = { Json.encodeToString(it) },
        decode = { Json.decodeFromString<StoredVoiceLibrary>(it) },
        save = store::save,
        remap = { library, _ -> library.also { require(it.schemaVersion == 1) } },
    )
}
