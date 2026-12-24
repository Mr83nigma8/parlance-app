package app.parlance.feature.dashboard.di

import android.content.Context
import app.parlance.core.vault.ConnectionVault
import app.parlance.feature.dashboard.AndroidReminderAlarm
import app.parlance.feature.dashboard.AndroidReminderNotifier
import app.parlance.feature.dashboard.DashboardPeople
import app.parlance.feature.dashboard.NoticeWords
import app.parlance.feature.dashboard.ReminderCenter
import app.parlance.feature.dashboard.encryptedDashboardStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object DashboardModule {

    /** One for the whole app, so the screen and the alarm never change reminders at the same time. */
    @Provides
    @Singleton
    fun provideReminderCenter(@ApplicationContext context: Context, vault: ConnectionVault): ReminderCenter = ReminderCenter(
        store = encryptedDashboardStore(context),
        people = DashboardPeople(vault),
        notifier = AndroidReminderNotifier(context),
        alarm = AndroidReminderAlarm(context),
        words = NoticeWords(context),
        clock = Clock::systemDefaultZone,
    )
}
