package app.parlance

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.robolectric.shadows.ShadowLog

// TEST DATA only. Check distinctive parts as well as whole messages, even when a screen
// discarded an envelope, a sender prefix or the rest of a URI.
internal const val TEST_NAME = "Ivara Testquill"
internal const val TEST_MESSAGE = "Meet by the saffron sundial?"
internal const val TEST_MEDIA = "sundial-test-media"

private val privateText = listOf(
    TEST_NAME, "Testquill", "journey_test_1", "journey_test_2", TEST_MESSAGE, "saffron sundial", TEST_MEDIA,
)

/** Call on the UI thread while the last screen is still alive. Include encrypted files too.
 * The test database is in memory, so no on-disk allowlist is necessary.
 */
internal fun MainActivity.checkJourneyPrivacy(vararg additional: String) {
    val markers = privateText + additional
    val saved = Bundle()
    InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(this, saved)
    assertFalse("No activity state was captured", saved.isEmpty)
    markers.forEach { assertFalse("Private text in activity state", saved.mentions(it)) }
    for (line in ShadowLog.getLogs()) {
        val text = listOf(line.tag, line.msg, line.throwable?.stackTraceToString()).joinToString(" ")
        assertFalse("Private text in Android log", markers.any { text.contains(it, ignoreCase = true) })
    }

    assertTrue("Missing private app directory", dataDir.isDirectory)
    val roots = listOfNotNull(
        dataDir, createDeviceProtectedStorageContext().dataDir, externalCacheDir?.parentFile, obbDir,
    ) + externalMediaDirs.filterNotNull()
    val needles = markers.flatMap { marker ->
        listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE).map { charset ->
            marker.toByteArray(charset).toString(Charsets.ISO_8859_1)
        }
    }
    for (root in roots.distinct()) {
        for (file in root.walkTopDown()) {
            assertFalse("Private text in a file name", markers.any { file.name.contains(it, ignoreCase = true) })
            if (!file.isFile) continue
            // Byte-for-byte search, including UTF-16 at odd offsets. Keep cross-buffer matches.
            file.bufferedReader(Charsets.ISO_8859_1).use { reader ->
                val buffer = CharArray(32 * 1024)
                val overlap = needles.maxOf { it.length } - 1
                var tail = ""
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    val chunk = tail + String(buffer, 0, count)
                    assertFalse("Private text in app storage", needles.any { chunk.contains(it) })
                    tail = chunk.takeLast(overlap)
                }
            }
        }
    }
}
