package app.parlance.feature.insights.di

import android.content.Context
import app.parlance.feature.insights.InsightsStore
import app.parlance.feature.insights.encryptedInsightsStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import javax.inject.Singleton

/** Clock providing today's date for ongoing live periods; swappable in tests. */
internal interface InsightsClock {
    fun today(): LocalDate
}

/** Hilt bindings for X Insights: encrypted on-device store and local-date clock. */
@Module
@InstallIn(SingletonComponent::class)
internal object InsightsModule {

    @Provides
    @Singleton
    fun provideInsightsStore(@ApplicationContext context: Context): InsightsStore =
        encryptedInsightsStore(context)

    @Provides
    @Singleton
    fun provideInsightsClock(): InsightsClock = object : InsightsClock {
        override fun today(): LocalDate = LocalDate.now()
    }
}
