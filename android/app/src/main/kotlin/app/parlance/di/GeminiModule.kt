package app.parlance.di

import app.parlance.core.gateway.BackgroundCleaner
import app.parlance.core.gateway.ChatGptWriter
import app.parlance.core.gateway.ChosenWriter
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.DateIdeaMaker
import app.parlance.core.gateway.GeminiKeySource
import app.parlance.core.gateway.GeminiKeyTester
import app.parlance.core.gateway.GeminiService
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.WriterChoice
import app.parlance.core.gateway.geminiService
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * How the app reaches AI: Gemini, straight from the phone with the owner's key from Settings
 * (docs/DECISIONS.md, 2026-12-17). Live use is awaiting physical-device verification.
 */
@Module
@InstallIn(SingletonComponent::class)
object GeminiModule {

    /** One client for the whole app, so the HTTP connection pool is shared. */
    @Provides
    @Singleton
    fun provideGeminiService(keys: GeminiKeySource, cap: DailyRequestCap): GeminiService = geminiService(keys, cap)

    /** Reply ideas and rewrites, from whoever he chose in Settings: Gemini, or his own ChatGPT. */
    @Provides
    fun provideReplyRepository(service: GeminiService, chatGpt: ChatGptWriter, choice: WriterChoice): ReplyRepository =
        ChosenWriter(service, chatGpt, choice)

    /** Date ideas made for one person. */
    @Provides
    fun provideDateIdeaMaker(service: GeminiService): DateIdeaMaker = service

    /** Tidies a photo's background, for the photo editor. */
    @Provides
    fun provideBackgroundCleaner(service: GeminiService): BackgroundCleaner = service

    /** Test the key, for Settings. */
    @Provides
    fun provideGeminiKeyTester(service: GeminiService): GeminiKeyTester = service
}
