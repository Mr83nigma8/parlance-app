package app.parlance.di

import app.parlance.MainActivity
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.WritingStyle
import app.parlance.feature.assist.ReplyScreenLauncher
import app.parlance.feature.voice.VoiceStyleSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** App-wide bindings. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** The reply chosen for Parlance Keyboard: one holder for the whole app, in memory only. */
    @Provides
    @Singleton
    fun provideReplyHandoff(): ReplyHandoff = ReplyHandoff()

    /** The chat read from the screen when the bubble was tapped, for the reply screen: in memory only. */
    @Provides
    @Singleton
    fun provideConversationHandoff(): ConversationHandoff = ConversationHandoff()

    /** Reply ideas use the style he chose in Your style (issue #142). */
    @Provides
    fun provideWritingStyle(source: VoiceStyleSource): WritingStyle = WritingStyle { source.guidance() }

    /** The bubble opens the reply screen in a fresh window of its own; Back returns to the chat. */
    @Provides
    fun provideReplyScreenLauncher(): ReplyScreenLauncher =
        ReplyScreenLauncher { context -> context.startActivity(MainActivity.replyToCaptureIntent(context)) }
}
