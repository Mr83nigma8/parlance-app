package app.parlance

import app.parlance.update.AppUpdater
import app.parlance.update.UpdateState
import app.parlance.update.newestBuild
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** One-tap updates up to the download. TEST DATA stands in for GitHub; installing needs a real phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AppUpdateTest {
    private val page = "https://github.com/Mr83nigma8/parlance-app/releases/download/parlance-latest/Parlance.apk"

    private fun release(name: String = "Parlance build 300", url: String = page, digest: String = "sha256:" + "a".repeat(64)) =
        """{"name":"$name","assets":[{"name":"Parlance.apk","size":1000,"digest":"$digest","browser_download_url":"$url"}]}"""

    @Test
    fun onlyThisProjectsFileWithAFingerprintCounts() {
        assertEquals(300, newestBuild(release())!!.number)
        assertNull(newestBuild(release(url = "https://example.com/Parlance.apk")))
        assertNull(newestBuild(release(digest = "")))
        assertNull(newestBuild(release(name = "Something else")))
        assertNull(newestBuild("not json"))
    }

    @Test
    fun aNewerBuildIsOfferedAndTroubleIsQuiet() = runBlocking {
        val updater = AppUpdater(RuntimeEnvironment.getApplication())
        updater.fetch = { throw IOException("TEST offline") }
        updater.check(installed = 200)
        assertEquals(UpdateState.None, updater.state)
        updater.fetch = { release() }
        updater.check(installed = 300)
        assertEquals(UpdateState.None, updater.state)
        updater.check(installed = 299)
        val ready = updater.state as UpdateState.Ready
        // Android hasn't been told it may install from Parlance yet.
        assertFalse(updater.update(ready.build))
        assertEquals(ready, updater.state)
    }
}
