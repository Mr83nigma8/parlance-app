package app.parlance.di

import app.parlance.core.gateway.ChatGptAccount
import app.parlance.core.gateway.ChatGptConfig
import app.parlance.core.gateway.ChatGptConnect
import app.parlance.core.gateway.ChatGptStore
import app.parlance.core.gateway.ChatGptWriter
import app.parlance.core.gateway.ConnectedWriters
import app.parlance.core.gateway.WriterChoice
import app.parlance.core.gateway.Writers
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * His own ChatGPT as the writer (owner request, 2026-12-30): Sign in with ChatGPT, straight from the phone.
 * Live use is awaiting physical-device verification.
 */
@Module
@InstallIn(SingletonComponent::class)
object ChatGptModule {

    private val config = ChatGptConfig.DEFAULT

    /** One for the whole app: OpenAI takes each renewal of the sign-in only once. It outlives Settings, which is behind the browser while he signs in. */
    @Provides
    @Singleton
    fun provideChatGptAccount(store: ChatGptStore): ChatGptAccount =
        ChatGptAccount.create(store, CoroutineScope(SupervisorJob() + Dispatchers.Default), config)

    @Provides
    fun provideChatGptConnect(account: ChatGptAccount): ChatGptConnect = account

    @Provides
    @Singleton
    fun provideChatGptWriter(account: ChatGptAccount): ChatGptWriter = ChatGptWriter.create(account, config)

    /** The switch in Reply ideas. */
    @Provides
    fun provideWriters(chatGpt: ChatGptConnect, choice: WriterChoice): Writers = ConnectedWriters(chatGpt, choice)
}
