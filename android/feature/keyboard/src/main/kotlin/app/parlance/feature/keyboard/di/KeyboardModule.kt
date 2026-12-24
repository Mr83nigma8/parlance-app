package app.parlance.feature.keyboard.di

import android.content.Context
import app.parlance.core.common.ReplyHandoff
import app.parlance.feature.keyboard.AndroidKeyboardSetup
import app.parlance.feature.keyboard.KeyboardAppRules
import app.parlance.feature.keyboard.KeyboardSetup
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Parlance Keyboard's setup, for Settings (the main keyboard), the reply screen and the keyboard. */
@Module
@InstallIn(SingletonComponent::class)
object KeyboardModule {

    @Provides
    @Singleton
    fun provideKeyboardSetup(@ApplicationContext context: Context): KeyboardSetup = AndroidKeyboardSetup(context)
}

/**
 * What the keyboard service takes from the app: Android creates the service, so Hilt doesn't inject
 * it. The reply comes from the app's one in-memory [ReplyHandoff], the same the reply screen fills.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface KeyboardDependencies {
    fun replyHandoff(): ReplyHandoff

    fun keyboardSetup(): KeyboardSetup

    fun keyboardAppRules(): KeyboardAppRules
}
