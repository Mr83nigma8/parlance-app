package app.parlance

import android.content.Intent
import app.parlance.update.AppUpdater
import app.parlance.update.UpdateState
import app.parlance.update.UpdatedReceiver
import app.parlance.update.newestBuild
import app.parlance.update.publishedBuild
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** One-tap updates up to the download. TEST DATA stands in for GitHub; installing needs a real phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AppUpdateTest {
    private val page = "https://github.com/Mr83nigma8/parlance-app/releases/download/parlance-latest/Parlance.apk"

    private fun release(name: String = "Parlance build 300", url: String = page, digest: String = "sha256:" + "a".repeat(64)) =
        """{"name":"$name","assets":[{"name":"Parlance.apk","size":1000,"digest":"$digest","browser_download_url":"$url"}]}"""

    @Before
    fun installsAreNotAllowedYet() = shadowOf(RuntimeEnvironment.getApplication().packageManager).setCanRequestPackageInstalls(false)

    private fun file(number: Int) = """{"name":"Parlance build $number","size":1000,"digest":"sha256:${"a".repeat(64)}"}"""

    @Test
    fun onlyThisProjectsFileWithAFingerprintCounts() {
        assertEquals(300, newestBuild(release())!!.number)
        assertNull(newestBuild(release(url = "https://example.com/Parlance.apk")))
        assertNull(newestBuild(release(digest = "")))
        assertNull(newestBuild(release(name = "Something else")))
        assertNull(newestBuild("not json"))
    }

    /** The small file beside the app, which GitHub hands out without counting. */
    @Test
    fun theFileBesideTheAppIsReadByTheSameRules() {
        assertEquals(newestBuild(release()), publishedBuild(file(300)))
        assertNull(publishedBuild(file(300).replace("a".repeat(64), "abc")))
        assertNull(publishedBuild(file(300).replace("Parlance build", "Something")))
        assertNull(publishedBuild("not json"))
    }

    /** The bubble keeps Parlance running for days, so nothing here may get stuck until it's restarted. */
    @Test
    fun itKeepsLookingAndAlwaysOffersTheNewest() = runBlocking {
        val updater = AppUpdater(RuntimeEnvironment.getApplication())
        val asked = mutableListOf<String>()
        var answer: (String) -> String = { throw IOException("TEST offline") }
        updater.fetch = { url -> asked += url; answer(url) }

        updater.look(installed = 299)
        assertEquals("Both addresses are tried", 2, asked.size)
        answer = { file(300) }
        updater.look(installed = 299)
        assertEquals("A look that failed doesn't count", 300, (updater.state as UpdateState.Ready).build.number)
        asked.clear()
        updater.look(installed = 299)
        assertTrue("A good one counts for ten minutes", asked.isEmpty())

        ShadowSystemClock.advanceBy(Duration.ofMinutes(11))
        answer = { file(301) }
        updater.look(installed = 299)
        assertEquals("The newer one takes its place", 301, (updater.state as UpdateState.Ready).build.number)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(11))
        updater.look(installed = 301)
        assertEquals("Installed since", UpdateState.None, updater.state)
    }

    @Test
    fun parlanceOpensAgainOnlyAfterItsOwnUpdate() {
        val app = RuntimeEnvironment.getApplication()
        val replaced = Intent(Intent.ACTION_MY_PACKAGE_REPLACED)
        UpdatedReceiver().onReceive(app, replaced)
        assertNull("Installed another way", shadowOf(app).nextStartedActivity)

        UpdatedReceiver.openAfterwards(app)
        UpdatedReceiver().onReceive(app, replaced)
        assertEquals(MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        UpdatedReceiver().onReceive(app, replaced)
        assertNull("Only once", shadowOf(app).nextStartedActivity)
    }

    @Test
    fun itGoesOnByItselfOnceHeHasAllowedIt() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val updater = AppUpdater(app)
        updater.fetch = { file(300) }
        updater.look(installed = 299)
        val ready = updater.state as UpdateState.Ready
        assertFalse("Android's page opens first", updater.update(ready.build))

        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        updater.openFile = { throw IOException("TEST the download starts") }
        updater.look(installed = 299)
        assertEquals("It went on, up to the download", UpdateState.Failed(ready.build), updater.state)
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
