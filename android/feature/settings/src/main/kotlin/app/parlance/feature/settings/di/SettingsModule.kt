package app.parlance.feature.settings.di

import android.content.Context
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.GeminiKeySource
import app.parlance.feature.settings.GeminiKeyStore
import app.parlance.feature.settings.SharedPreferencesCapStorage
import app.parlance.feature.settings.encryptedGeminiKeyStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** What Settings keeps for the rest of the app: the Gemini key and the daily request limit. */
@Module
@InstallIn(SingletonComponent::class)
object SettingsModule {

    /** One store for the whole app. Nothing is read until it's first used. */
    @Provides
    @Singleton
    fun provideGeminiKeyStore(@ApplicationContext context: Context): GeminiKeyStore = encryptedGeminiKeyStore(context)

    /** The Gemini client reads the key from the same store. */
    @Provides
    fun provideGeminiKeySource(store: GeminiKeyStore): GeminiKeySource = store

    /** One daily limit for the whole app, so every request counts against the same number. */
    @Provides
    @Singleton
    fun provideDailyRequestCap(@ApplicationContext context: Context): DailyRequestCap =
        DailyRequestCap(SharedPreferencesCapStorage(context))
}
