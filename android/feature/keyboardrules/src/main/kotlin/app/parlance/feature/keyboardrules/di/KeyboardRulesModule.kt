package app.parlance.feature.keyboardrules.di

import android.content.Context
import app.parlance.feature.keyboardrules.AndroidInstalledAppLister
import app.parlance.feature.keyboardrules.InstalledAppLister
import app.parlance.feature.keyboardrules.KeyboardRules
import app.parlance.feature.keyboardrules.KeyboardRulesRepository
import app.parlance.feature.keyboardrules.encryptedKeyboardRulesStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Millisecond clock for timed pauses; swappable in tests. */
internal interface KeyboardRulesClock {
    fun nowEpochMillis(): Long
}

/** Hilt bindings for Keyboard rules: encrypted repository, public [KeyboardRules], and launcher app lister. */
@Module
@InstallIn(SingletonComponent::class)
internal object KeyboardRulesModule {

    @Provides
    @Singleton
    fun provideKeyboardRulesRepository(@ApplicationContext context: Context): KeyboardRulesRepository =
        KeyboardRulesRepository(encryptedKeyboardRulesStore(context))

    @Provides
    @Singleton
    fun provideKeyboardRules(repository: KeyboardRulesRepository): KeyboardRules = repository

    @Provides
    @Singleton
    fun provideInstalledAppLister(@ApplicationContext context: Context): InstalledAppLister =
        AndroidInstalledAppLister(context.applicationContext)

    @Provides
    @Singleton
    fun provideKeyboardRulesClock(): KeyboardRulesClock = object : KeyboardRulesClock {
        override fun nowEpochMillis(): Long = System.currentTimeMillis()
    }
}
