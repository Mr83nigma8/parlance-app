package app.parlance.di

import app.parlance.MainActivity
import app.parlance.core.common.BuildEdition
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.feature.assist.ReplyScreenLauncher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** App-wide bindings. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** Parlance is one app with every feature (issue #39), so it is always the Full edition. */
    @Provides
    fun provideBuildEdition(): BuildEdition = BuildEdition.FULL

    /** The reply chosen for Parlance Keyboard: one holder for the whole app, in memory only. */
    @Provides
    @Singleton
    fun provideReplyHandoff(): ReplyHandoff = ReplyHandoff()

    /** The chat read from the screen when the bubble was tapped, for the reply screen: in memory only. */
    @Provides
    @Singleton
    fun provideConversationHandoff(): ConversationHandoff = ConversationHandoff()

    /** The bubble opens the reply screen in a fresh window of its own; Back returns to the chat. */
    @Provides
    fun provideReplyScreenLauncher(): ReplyScreenLauncher =
        ReplyScreenLauncher { context -> context.startActivity(MainActivity.replyToCaptureIntent(context)) }
}
