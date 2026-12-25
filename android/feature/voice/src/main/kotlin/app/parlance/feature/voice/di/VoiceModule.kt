package app.parlance.feature.voice.di

import android.content.Context
import app.parlance.core.common.UseLearning
import app.parlance.feature.voice.AndroidVoiceChatFileReader
import app.parlance.feature.voice.VoiceChatFileReader
import app.parlance.feature.voice.VoiceStyleRepository
import app.parlance.feature.voice.VoiceStyleSource
import app.parlance.feature.voice.encryptedVoiceStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Hilt bindings for X Voice: one encrypted repository and the public [VoiceStyleSource]. */
@Module
@InstallIn(SingletonComponent::class)
internal object VoiceModule {

    @Provides
    @Singleton
    fun provideVoiceStyleRepository(@ApplicationContext context: Context): VoiceStyleRepository =
        VoiceStyleRepository(encryptedVoiceStore(context))

    @Provides
    @Singleton
    fun provideVoiceStyleSource(repository: VoiceStyleRepository): VoiceStyleSource = repository

    @Provides
    @Singleton
    fun provideUseLearning(repository: VoiceStyleRepository): UseLearning = repository

    @Provides
    @Singleton
    fun provideVoiceChatFileReader(@ApplicationContext context: Context): VoiceChatFileReader =
        AndroidVoiceChatFileReader(context)
}
