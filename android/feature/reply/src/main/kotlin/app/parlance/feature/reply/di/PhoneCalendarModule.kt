package app.parlance.feature.reply.di

import android.content.Context
import app.parlance.feature.reply.AndroidPhoneCalendar
import app.parlance.feature.reply.PhoneCalendar
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object PhoneCalendarModule {
    @Provides
    fun providePhoneCalendar(@ApplicationContext context: Context): PhoneCalendar = AndroidPhoneCalendar(context)
}
