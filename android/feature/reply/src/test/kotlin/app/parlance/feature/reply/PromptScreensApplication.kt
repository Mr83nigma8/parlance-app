package app.parlance.feature.reply

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot

/**
 * Test only, named in robolectric.properties. On a phone Compose hears of a changed state through a message
 * on the main thread. Robolectric empties that thread between tests, and once Compose's own message was among
 * the lost ones, it never sent another: screens in later tests changed late, so a tap could land where a
 * button had just been (2026-12-28). This tells Compose too, in a way that can't get stuck.
 */
class PromptScreensApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (listening) return
        listening = true
        Snapshot.registerGlobalWriteObserver {
            Handler(Looper.getMainLooper()).post { Snapshot.sendApplyNotifications() }
        }
    }

    private companion object {
        var listening = false
    }
}
