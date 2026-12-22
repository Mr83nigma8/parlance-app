package app.parlance.feature.recording.di

import android.content.Context
import app.parlance.core.gateway.GeminiService
import app.parlance.core.gateway.ProfileReader
import app.parlance.feature.recording.GallerySaver
import app.parlance.feature.recording.MediaStoreGallerySaver
import app.parlance.feature.recording.PhoneRecordingFrames
import app.parlance.feature.recording.RecordingFrames
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

/** What the recording screen needs from the phone, and the app's one Gemini client, with its daily cap. */
@Module
@InstallIn(SingletonComponent::class)
object RecordingModule {
    @Provides
    fun provideProfileReader(service: GeminiService): ProfileReader = service

    @Provides
    fun provideRecordingFrames(@ApplicationContext context: Context): RecordingFrames = PhoneRecordingFrames(context)

    @Provides
    fun provideGallerySaver(@ApplicationContext context: Context): GallerySaver = MediaStoreGallerySaver(context)
}
