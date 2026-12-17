package app.parlance.feature.reply.di

import app.parlance.core.gateway.AppCheckTokenProvider
import app.parlance.core.gateway.GatewayConfig
import app.parlance.core.gateway.IdTokenProvider
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.httpReplyRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ReplyModule {

    /** Reply suggestions from the AI gateway. One per app, so the HTTP connection pool is shared. */
    @Provides
    @Singleton
    fun provideReplyRepository(
        config: GatewayConfig,
        idTokens: IdTokenProvider,
        appCheckTokens: AppCheckTokenProvider,
    ): ReplyRepository = httpReplyRepository(config, idTokens, appCheckTokens)
}
