package app.parlance.di

import android.content.Context
import app.parlance.feature.assist.AssistSetup
import app.parlance.feature.dashboard.HomeAgenda
import app.parlance.feature.dashboard.QuickReminder
import app.parlance.feature.keepintouch.WhoseTurn
import app.parlance.update.AppUpdater
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface QuickReminderEntryPoint {
    fun quickReminder(): QuickReminder

    fun homeAgenda(): HomeAgenda

    fun whoseTurn(): WhoseTurn

    fun appUpdater(): AppUpdater

    fun assistSetup(): AssistSetup
}

/** Adds to the dashboard's reminders from another screen. */
internal fun Context.quickReminder(): QuickReminder =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).quickReminder()

/** What's coming up, for the home screen. */
internal fun Context.homeAgenda(): HomeAgenda =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).homeAgenda()

/** Who is waiting for his answer, for the home screen. */
internal fun Context.whoseTurn(): WhoseTurn =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).whoseTurn()

<<<<<<< HEAD
/** Whether the bubble can read, for the home screen. */
internal fun Context.assistSetup(): AssistSetup =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).assistSetup()

=======
>>>>>>> origin/main
/** One-tap updates, for the home screen. */
internal fun Context.appUpdater(): AppUpdater =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).appUpdater()
