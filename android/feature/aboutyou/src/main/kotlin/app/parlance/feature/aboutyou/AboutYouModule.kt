package app.parlance.feature.aboutyou

import android.content.Context
import app.parlance.core.backupparts.BackupPart
import app.parlance.core.backupparts.StoredPart
import app.parlance.core.gateway.AboutUser
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object AboutYouModule {

    @Provides
    @Singleton
    fun provideStore(@ApplicationContext context: Context): AboutYouStore = AboutYouStore.onPhone(context)

    /** Reply ideas, rewrites and date ideas know him from here. */
    @Provides
    fun provideAboutUser(store: AboutYouStore): AboutUser = store

    @Provides
    @IntoSet
    fun provideBackupPart(store: AboutYouStore): BackupPart = backupPart(store)

    internal fun backupPart(store: AboutYouStore): BackupPart = StoredPart<StoredNotes>(
        id = "aboutyou",
        read = store::load,
        empty = { it.notes.isEmpty() },
        encode = { AboutYouStore.json.encodeToString(StoredNotes.serializer(), it) },
        decode = { AboutYouStore.json.decodeFromString(StoredNotes.serializer(), it) },
        save = { notes ->
            store.update { notes }
            true
        },
        remap = { notes, _ -> notes.also { require(it.schemaVersion == 1) } },
    )
}
