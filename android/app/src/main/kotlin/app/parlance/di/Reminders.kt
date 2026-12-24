package app.parlance.di

import android.content.Context
import app.parlance.feature.dashboard.QuickReminder
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface QuickReminderEntryPoint {
    fun quickReminder(): QuickReminder
}

/** Adds to the dashboard's reminders from another screen. */
internal fun Context.quickReminder(): QuickReminder =
    EntryPointAccessors.fromApplication(applicationContext, QuickReminderEntryPoint::class.java).quickReminder()
