package app.parlance.feature.makeover.di

import android.content.Context
import app.parlance.core.gateway.GeminiService
import app.parlance.core.gateway.ProfileWriter
import app.parlance.feature.makeover.MakeoverStore
import app.parlance.feature.makeover.ProfilePhotos
import app.parlance.feature.makeover.encryptedMakeoverStore
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import javax.inject.Singleton

/** Clock providing today's date when saving a report snapshot; swappable in tests. */
internal interface MakeoverClock {
    fun today(): LocalDate
}

/** Hilt bindings for X Makeover: encrypted store, local-date clock, and Gemini profile writer. */
@Module
@InstallIn(SingletonComponent::class)
internal object MakeoverModule {

    @Provides
    @Singleton
    fun provideMakeoverStore(@ApplicationContext context: Context): MakeoverStore =
        encryptedMakeoverStore(context)

    @Provides
    @Singleton
    fun provideMakeoverClock(): MakeoverClock = object : MakeoverClock {
        override fun today(): LocalDate = LocalDate.now()
    }

    @Provides
    fun provideProfileWriter(service: GeminiService): ProfileWriter = service
}

/**
 * Optional coordinator binding for [ProfilePhotos] (issue #190). Allows `:app` to build cleanly
 * before `:feature:photos` is bound, and automatically supplies the real lineup once bound.
 */
@Module
@InstallIn(SingletonComponent::class)
internal interface MakeoverOptionalBindingsModule {
    @BindsOptionalOf
    fun bindOptionalProfilePhotos(): ProfilePhotos
}
