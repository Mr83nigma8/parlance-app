package app.parlance.feature.reply.di

import android.content.Context
import app.parlance.core.gateway.ChatReader
import app.parlance.core.gateway.GeminiService
import app.parlance.feature.reply.ContentScreenshotPreparer
import app.parlance.feature.reply.LastChoices
import app.parlance.feature.reply.PhoneLastChoices
import app.parlance.feature.reply.ScreenshotPreparer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

/** What the reply screen needs to read chats (issue #51): Gemini, and the phone's picked pictures. */
@Module
@InstallIn(SingletonComponent::class)
object ReplyModule {

    /** Screenshots and pasted text are read by the app's one Gemini client, with the same key and daily cap. */
    @Provides
    fun provideChatReader(service: GeminiService): ChatReader = service

    /** The goal, tone and spice he used last in each app. */
    @Provides
    fun provideLastChoices(@ApplicationContext context: Context): LastChoices = PhoneLastChoices(context)

    @Provides
    fun provideScreenshotPreparer(@ApplicationContext context: Context): ScreenshotPreparer = ContentScreenshotPreparer(context)
}
