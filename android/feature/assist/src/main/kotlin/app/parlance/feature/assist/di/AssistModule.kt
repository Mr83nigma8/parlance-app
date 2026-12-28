package app.parlance.feature.assist.di

import android.content.Context
import app.parlance.core.common.ChatAreaFrames
import app.parlance.core.common.ConversationHandoff
import app.parlance.feature.assist.AndroidAssistSetup
import app.parlance.feature.assist.AssistReader
import app.parlance.feature.assist.AssistSetup
import app.parlance.feature.assist.ReplyScreenLauncher
import app.parlance.feature.assist.ScreenPictures
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Screen reading and the bubble, for Settings, and the chat-area frame, for the reply screen. */
@Module
@InstallIn(SingletonComponent::class)
object AssistModule {

    @Provides
    @Singleton
    fun provideAssistSetup(@ApplicationContext context: Context): AssistSetup = AndroidAssistSetup(context)

    /** The reply screen's Adjust chat area (issue #61): the frame over the app the chat came from. */
    @Provides
    fun provideChatAreaFrames(@ApplicationContext context: Context): ChatAreaFrames =
        ChatAreaFrames { source -> AssistReader.adjustChatArea(context, source) }
}

/**
 * What the bubble and the screenshot service take from the app: Android creates them, so Hilt doesn't
 * inject them. The conversation goes into the app's one in-memory [ConversationHandoff], which the
 * reply screen empties, and pictures go to [ScreenPictures].
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AssistDependencies {
    fun conversationHandoff(): ConversationHandoff

    fun replyScreenLauncher(): ReplyScreenLauncher

    fun screenPictures(): ScreenPictures
}
