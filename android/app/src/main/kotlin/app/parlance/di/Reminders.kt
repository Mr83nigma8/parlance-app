package app.parlance.di

import android.content.Context
import app.parlance.feature.dashboard.HomeAgenda
import app.parlance.feature.dashboard.QuickReminder
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface QuickReminderEntryPoint {
    fun quickReminder(): QuickReminder

    fun homeAgenda(): HomeAgenda
}

/** Adds to the dashboard's reminders from another screen. */
internal fun Context.quickReminder(): QuickReminder =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).quickReminder()

/** What's coming up, for the home screen. */
internal fun Context.homeAgenda(): HomeAgenda =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).homeAgenda()
