package app.parlance

import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.navigation3.runtime.NavKey
import app.parlance.feature.connections.PeopleRoute
import app.parlance.feature.recording.RecordingRoute
import app.parlance.feature.reply.ReplyRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What a long press on the icon offers (2026-12-28). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ShortcutsTest {

    @Test
    fun theIconOffersThreeScreensAndCarriesNothing() {
        val context = RuntimeEnvironment.getApplication()
        context.offerShortcuts()

        val offered = context.getSystemService(ShortcutManager::class.java).dynamicShortcuts
        assertEquals(listOf("Reply ideas", "Screen recording", "People"), offered.sortedBy { it.rank }.map { it.shortLabel.toString() })
        for (shortcut in offered) {
            val intent = checkNotNull(shortcut.intent)
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            assertTrue("Nothing goes along", intent.extras == null || intent.extras!!.isEmpty)
            assertNull(intent.data)
        }
    }

    @Test
    fun eachOneOpensItsScreenAndNothingElseDoes() {
        val routes: List<NavKey> = listOf(ReplyRoute, RecordingRoute(), PeopleRoute)
        assertEquals(routes, Shortcut.entries.map { shortcutFor(it.action)?.route })
        assertNull(shortcutFor(Intent.ACTION_MAIN))
        assertNull(shortcutFor(null))
    }
}
