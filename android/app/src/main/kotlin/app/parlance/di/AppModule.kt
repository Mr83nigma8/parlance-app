package app.parlance.di

import app.parlance.BuildConfig
import app.parlance.core.common.BuildEdition
import app.parlance.core.common.ReplyHandoff
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** App-wide bindings. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** Which version of the app this is (Play-safe or Full), from the Gradle product flavor. */
    @Provides
    fun provideBuildEdition(): BuildEdition = BuildEdition.fromFlavor(BuildConfig.FLAVOR)

    /** The reply chosen for Parlance Keyboard: one holder for the whole app, in memory only. */
    @Provides
    @Singleton
    fun provideReplyHandoff(): ReplyHandoff = ReplyHandoff()
}
