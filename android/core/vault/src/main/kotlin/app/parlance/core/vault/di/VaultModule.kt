package app.parlance.core.vault.di

import android.content.Context
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.encryptedConnectionVault
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Provides the vault to the app. The People screens use it (`:feature:connections`, issue #56). */
@Module
@InstallIn(SingletonComponent::class)
object VaultModule {

    /** One vault for the whole app. Nothing is opened, created or read until it's first used. */
    @Provides
    @Singleton
    fun provideConnectionVault(@ApplicationContext context: Context): ConnectionVault =
        encryptedConnectionVault(context)
}

/**
 * Reaches the vault from code that Hilt doesn't inject, such as the keyboard service later. It
 * also makes the app's Hilt build check the vault's wiring.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface VaultEntryPoint {
    fun connectionVault(): ConnectionVault
}
