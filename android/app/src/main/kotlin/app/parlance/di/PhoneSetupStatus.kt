package app.parlance.di

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.parlance.core.gateway.GeminiKeySource
import app.parlance.core.gateway.StoredKey
import app.parlance.core.vault.ConnectionVault
import app.parlance.feature.keyboard.KeyboardSetup
import app.parlance.feature.keyboard.usableMainKeyboardId
import app.parlance.feature.setup.SetupStatus
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** What the setup checklist can't see from its own module (issue #162): yes or no answers only. */
private class PhoneSetupStatus(private val app: SetupStatusEntryPoint) : SetupStatus {
    override suspend fun hasGeminiKey(): Boolean = app.geminiKeySource().storedKey() is StoredKey.Present

    override suspend fun hasMainKeyboard(): Boolean = app.keyboardSetup().usableMainKeyboardId() != null

    override suspend fun hasPerson(): Boolean = app.connectionVault().connections().isNotEmpty()
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface SetupStatusEntryPoint {
    fun geminiKeySource(): GeminiKeySource

    fun keyboardSetup(): KeyboardSetup

    fun connectionVault(): ConnectionVault
}

internal fun Context.setupStatus(): SetupStatus =
    PhoneSetupStatus(EntryPointAccessors.fromApplication(applicationContext, SetupStatusEntryPoint::class.java))

/** Parlance's page in the phone's notification settings. Nothing happens if the phone has none. */
internal fun openNotificationSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    } catch (missing: ActivityNotFoundException) {
        // The checklist still says whether notifications are on.
    }
}
