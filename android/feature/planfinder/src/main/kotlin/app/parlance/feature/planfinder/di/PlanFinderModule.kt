package app.parlance.feature.planfinder.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.ZonedDateTime
import javax.inject.Singleton

/** Clock providing current local date/time with zone for Plan finder; swappable in tests. */
internal interface PlanFinderClock {
    fun now(): ZonedDateTime
}

/** Hilt bindings for Plan finder (in-memory only — no storage or network bindings). */
@Module
@InstallIn(SingletonComponent::class)
internal object PlanFinderModule {

    @Provides
    @Singleton
    fun providePlanFinderClock(): PlanFinderClock = object : PlanFinderClock {
        override fun now(): ZonedDateTime = ZonedDateTime.now()
    }
}
