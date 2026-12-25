package app.parlance.lock

import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.parlance.core.common.AppLock
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [AppLock] on the phone, off until he turns it on in Settings. Parlance then asks when it starts, and
 * after [AWAY_MILLIS] away, so copying a reply into a chat and coming back doesn't ask every time. Only
 * the on or off choice is stored. Main thread only.
 *
 * A phone that no longer has a screen lock has nothing to ask for, so Parlance opens: it could never be
 * unlocked otherwise.
 */
@Singleton
class PhoneLock @Inject constructor(@param:ApplicationContext private val context: Context) : AppLock {
    private val choice by lazy { context.getSharedPreferences(FILE, Context.MODE_PRIVATE) }

    /** Parlance's screens are covered until he unlocks. */
    var isLocked by mutableStateOf(false)
        private set

    private var unlockedHere = false
    private var leftAt: Long? = null

    override val isOn: Boolean get() = choice.getBoolean(ON, false)

    override val canTurnOn: Boolean get() = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    override fun setOn(on: Boolean) {
        choice.edit().putBoolean(ON, on).apply()
        unlockedHere = !on
        isLocked = on && canTurnOn
    }

    /** Parlance is coming to the front. */
    fun onShown() {
        val away = leftAt?.let { SystemClock.elapsedRealtime() - it } ?: 0
        if (!isOn || !canTurnOn) isLocked = false else if (!unlockedHere || away > AWAY_MILLIS) isLocked = true
    }

    /** Parlance left the screen. */
    fun onHidden() {
        leftAt = SystemClock.elapsedRealtime()
    }

    fun onUnlocked() {
        unlockedHere = true
        leftAt = null
        isLocked = false
    }

    companion object {
        const val AWAY_MILLIS = 5 * 60_000L
        private const val FILE = "app_lock"
        private const val ON = "on"
    }
}
