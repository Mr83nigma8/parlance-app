package app.parlance.feature.assist

import android.service.quicksettings.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The bubble's switch in Quick Settings (2026-12-28). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class BubbleTileTest {
    private val app = RuntimeEnvironment.getApplication()

    /** A tap then opens the phone's accessibility settings, which only a real phone's Quick Settings can do. */
    @Test
    fun withoutScreenReadingItShowsOffWhateverTheSwitchSays() {
        val tile = Robolectric.setupService(BubbleTileService::class.java)
        tile.onStartListening()

        assertEquals(Tile.STATE_INACTIVE, tile.qsTile.state)
        assertTrue("The switch itself is left alone", AndroidAssistSetup(app).isBubbleOn())
    }
}
