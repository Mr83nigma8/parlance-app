package app.parlance.feature.assist

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * The bubble's switch in Quick Settings, so he can put it away or bring it back from any app
 * (owner-delegated, 2026-12-28). It turns the same switch as Settings does and reads nothing. While
 * screen reading is off, a tap opens the phone's accessibility settings, where it's turned on.
 */
class BubbleTileService : TileService() {

    private val setup by lazy { AndroidAssistSetup(this) }

    override fun onStartListening() = refresh()

    override fun onClick() {
        if (!setup.isScreenReadingOn()) return openScreenReading()
        setup.setBubbleOn(!setup.isBubbleOn())
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        tile.state = if (setup.isScreenReadingOn() && setup.isBubbleOn()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The other way needs Android 14.
    private fun openScreenReading() {
        val settings = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, settings, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(settings)
        }
    }
}

/** True where Android can offer to add the bubble's switch to Quick Settings itself. */
fun canOfferBubbleTile(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Android asks him whether to add the bubble's switch to Quick Settings, or says it's already there. */
fun offerBubbleTile(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
        ComponentName(context, BubbleTileService::class.java),
        context.getString(R.string.assist_tile_label),
        Icon.createWithResource(context, R.drawable.assist_ic_tile),
        context.mainExecutor,
    ) {}
}
