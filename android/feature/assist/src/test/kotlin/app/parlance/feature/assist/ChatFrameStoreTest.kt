package app.parlance.feature.assist

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.parlance.core.common.ChatSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What's stored for a chat-area frame (issue #61), with Android 17's real preferences on Robolectric:
 * only the screen, the app's package or the website's domain, and the rectangle. Every app and site
 * here is invented.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChatFrameStoreTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val prefs get() = app.getSharedPreferences(ChatFrameStore.FILE, Context.MODE_PRIVATE)
    private val cover = ScreenKind(inner = false, landscape = false)
    private val inner = ScreenKind(inner = true, landscape = false)
    private val site = ChatSource("com.android.chrome", "nightowl-social.example", "Example Browser")

    @Before
    fun startWithNoFrames() {
        prefs.edit().clear().commit()
    }

    @Test
    fun onlyTheAppOrWebsiteTheScreenAndTheRectangleAreStored() {
        ChatFrameStore.remember(app, FrameKey.of(site, inner), FrameRect(0.0, 0.1, 0.5, 0.9))
        ChatFrameStore.remember(app, FrameKey.of(ChatSource("com.example.chat", appName = "Example Chat"), cover), FrameRect(0.04, 0.12, 0.96, 0.86))

        assertEquals(
            mapOf(
                "inner-portrait|site:nightowl-social.example" to "0.0000,0.1000,0.5000,0.9000",
                "cover-portrait|app:com.example.chat" to "0.0400,0.1200,0.9600,0.8600",
            ),
            prefs.all,
        )
        val everything = prefs.all.toString()
        assertFalse("Not the app's name, nor the browser's", "Example" in everything)
        assertFalse("Never the browser for a website's frame", "chrome" in everything)
    }

    @Test
    fun eachScreenWebsiteAndAppKeepsItsOwnFrame() {
        ChatFrameStore.remember(app, FrameKey.of(site, cover), FrameRect(0.0, 0.2, 1.0, 0.8))

        assertEquals(FrameRect(0.0, 0.2, 1.0, 0.8), ChatFrameStore.frame(app, FrameKey.of(site, cover)))
        assertNull("The inner screen has its own", ChatFrameStore.frame(app, FrameKey.of(site, inner)))
        assertNull("So has another website", ChatFrameStore.frame(app, FrameKey.of(ChatSource("com.android.chrome", "other-site.example"), cover)))
        assertNull("And the browser itself", ChatFrameStore.frame(app, FrameKey.of(ChatSource("com.android.chrome"), cover)))

        ChatFrameStore.remember(app, FrameKey.of(site, cover), FrameRect(0.1, 0.3, 0.9, 0.7))

        assertEquals("A new frame replaces the old one", FrameRect(0.1, 0.3, 0.9, 0.7), ChatFrameStore.frame(app, FrameKey.of(site, cover)))
        assertEquals(1, prefs.all.size)
    }

    @Test
    fun aDamagedEntryIsNoFrame() {
        prefs.edit().putString("cover-portrait|app:com.example.chat", "not a frame").commit()

        assertNull(ChatFrameStore.frame(app, FrameKey.of(ChatSource("com.example.chat"), cover)))
    }
}
