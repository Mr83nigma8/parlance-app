package app.parlance.lock

import app.parlance.core.common.AppLock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object LockModule {
    @Provides
    fun provideAppLock(lock: PhoneLock): AppLock = lock

    @Provides
    fun providePhoneUnlock(): PhoneUnlock = AndroidPhoneUnlock()
}
