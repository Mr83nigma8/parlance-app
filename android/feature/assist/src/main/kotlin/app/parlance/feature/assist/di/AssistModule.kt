package app.parlance.feature.assist.di

import android.content.Context
import app.parlance.core.common.ConversationHandoff
import app.parlance.feature.assist.AndroidAssistSetup
import app.parlance.feature.assist.AssistSetup
import app.parlance.feature.assist.ReplyScreenLauncher
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Screen reading and the bubble, for Settings. */
@Module
@InstallIn(SingletonComponent::class)
object AssistModule {

    @Provides
    @Singleton
    fun provideAssistSetup(@ApplicationContext context: Context): AssistSetup = AndroidAssistSetup(context)
}

/**
 * What the bubble and the screenshot service take from the app: Android creates them, so Hilt doesn't
 * inject them. The conversation goes into the app's one in-memory [ConversationHandoff], which the
 * reply screen empties.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AssistDependencies {
    fun conversationHandoff(): ConversationHandoff

    fun replyScreenLauncher(): ReplyScreenLauncher
}
