package app.parlance.di

import app.parlance.BuildConfig
import app.parlance.core.gateway.AppCheckTokenProvider
import app.parlance.core.gateway.FirebaseNotConfigured
import app.parlance.core.gateway.GatewayConfig
import app.parlance.core.gateway.IdTokenProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** How this build reaches the AI gateway. */
@Module
@InstallIn(SingletonComponent::class)
object GatewayModule {

    /** The gateway's address, from the parlanceGatewayUrl Gradle property. Empty means not connected. */
    @Provides
    fun provideGatewayConfig(): GatewayConfig = GatewayConfig(BuildConfig.GATEWAY_URL)

    /**
     * PLACEHOLDER until Firebase is set up in the app (google-services.json, sign-in and App Check
     * arrive in a later change): there's no ID token, so the reply screen says AI isn't connected
     * and nothing is sent.
     */
    @Provides
    fun provideIdTokenProvider(): IdTokenProvider = FirebaseNotConfigured

    /** PLACEHOLDER until Firebase App Check is set up in the app, as above. */
    @Provides
    fun provideAppCheckTokenProvider(): AppCheckTokenProvider = FirebaseNotConfigured
}
