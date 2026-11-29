package app.parlance.di

import app.parlance.BuildConfig
import app.parlance.core.common.BuildEdition
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** App-wide bindings that depend on how this build was made. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** Which version of the app this is (Play-safe or Full), from the Gradle product flavor. */
    @Provides
    fun provideBuildEdition(): BuildEdition = BuildEdition.fromFlavor(BuildConfig.FLAVOR)
}
