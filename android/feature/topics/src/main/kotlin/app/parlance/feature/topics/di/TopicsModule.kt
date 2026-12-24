package app.parlance.feature.topics.di

import android.content.Context
import app.parlance.feature.topics.TopicsStore
import app.parlance.feature.topics.encryptedTopicsStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Hilt bindings for Things to talk about: encrypted saved/used marks store. */
@Module
@InstallIn(SingletonComponent::class)
internal object TopicsModule {

    @Provides
    @Singleton
    fun provideTopicsStore(@ApplicationContext context: Context): TopicsStore =
        encryptedTopicsStore(context)
}
