package app.parlance.feature.assist

import android.provider.Settings
import android.service.quicksettings.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The bubble's switch in Quick Settings (2026-12-28). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class BubbleTileTest {
    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun withoutScreenReadingATapOpensWhereItsTurnedOn() {
        val tile = Robolectric.setupService(BubbleTileService::class.java)
        tile.onStartListening()
        assertEquals(Tile.STATE_INACTIVE, tile.qsTile.state)

        tile.onClick()

        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(app).nextStartedActivity?.action)
        assertTrue("The switch itself is left alone", AndroidAssistSetup(app).isBubbleOn())
    }
}
