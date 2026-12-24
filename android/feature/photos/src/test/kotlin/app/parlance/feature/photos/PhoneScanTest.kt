package app.parlance.feature.photos

import android.net.Uri
import app.parlance.core.photoquality.PhotoQualityAnalyzer
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which photos a scan looks at and suggests. TEST DATA: made-up numbers, no pictures. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PhoneScanTest {

    private fun photo(name: String, at: Long = 0) = PhonePhoto(Uri.parse("content://test/$name"), name, at)

    @Test
    fun facesComeFirstThenQualityThenNewest() {
        val photos = listOf(photo("view"), photo("old", 1), photo("new", 2), photo("poor"), photo("copy"), photo("saved"), photo("unread"))
        val scanned = mapOf(
            "view" to ScannedPhoto(99, 0x00000000FFFFFFFFL, faces = 0),
            "old" to ScannedPhoto(80, 0x0000FFFF0000FFFFL, faces = 1),
            "new" to ScannedPhoto(80, 0x00FF00FF00FF00FFL, faces = 2),
            "poor" to ScannedPhoto(0, 0x0F0F0F0F0F0F0F0FL),
            "copy" to ScannedPhoto(75, 0x00FF00FF00FF00FEL, faces = 1),
            "saved" to ScannedPhoto(95, 0x3333333333333333L, faces = 1),
        )
        val library = listOf(0x3333333333333333L)
        assertEquals(listOf("new", "old", "view"), bestOfScan(photos, scanned, library, most = 9).map { it.key })
        assertEquals(listOf("new"), bestOfScan(photos, scanned, library, most = 1).map { it.key })
    }

    @Test
    fun screenshotsSavedLineupsAndTinyPicturesAreSkipped() {
        assertFalse(worthScanning("DCIM/Screenshots/", 1080, 2400))
        assertFalse(worthScanning("Pictures/Parlance/", 3000, 2000))
        assertFalse(worthScanning("Download/", 200, 900))
        assertTrue(worthScanning("DCIM/Camera/", 4000, 3000))
        assertTrue("An unknown size", worthScanning(null, 0, 0))
    }

    @Test
    fun v1ScoresAreNeverReusedAfterChangingTheDecodeSize() {
        assertNull(scanFromJson("""{"version":1,"photos":{"a":{"score":85,"hash":3}}}"""))
        val saved = mapOf("a" to ScannedPhoto(91, 5)).toScanJson()
        assertTrue(saved.contains("\"version\":2"))
    }

    @Test
    fun cameraSizesAreBoundedAndInvalidHeadersAreRejectedBeforeDecode() {
        assertEquals(512 to 384, scanTarget(4000, 3000))
        assertEquals(512 to 400, scanTarget(8000, 6250))
        assertEquals(512 to 400, scanTarget(16000, 12500))
        assertEquals(400 to 512, scanTarget(12500, 16000))
        assertEquals(200 to 200, scanTarget(400, 400))
        assertNull(scanTarget(0, 600))
        assertNull(scanTarget(600, -1))
        assertNull(scanTarget(20000, 20000))
        assertNull(scanTarget(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun workersRespondToCoresHeapAndAndroidWarnings() {
        val mib = 1024L * 1024
        assertEquals(1, scanParallelism(1, 512 * mib))
        assertEquals(2, scanParallelism(3, 512 * mib))
        assertEquals(1, scanParallelism(8, 40 * mib))
        assertEquals(2, scanParallelism(8, 96 * mib))
        var bytes = 256 * mib
        ScanBudget(cores = 8, headroom = { bytes }).use { budget ->
            assertEquals(4, budget.limit())
            bytes = 96 * mib
            assertEquals(2, budget.limit())
            budget.onTrimMemory(10)
            bytes = 256 * mib
            assertEquals(1, budget.limit())
        }
        ScanBudget(cores = 8, headroom = { bytes }).use { budget ->
            budget.onLowMemory()
            assertEquals(1, budget.limit())
        }
    }

    @Test
    fun pressureDrainsActiveReadsBeforeAdmittingOneAtATime() = runTest {
        val input = List(9) { photo(it.toString()) }
        var limit = 3
        var reading = 0
        var peak = 0
        val finished = mutableListOf<String>()
        scanPending(input.iterator(), { limit }, read = { item ->
            reading++
            peak = maxOf(peak, reading)
            if (limit == 1) assertEquals(1, reading)
            delay(if (item === input.first()) 1L else 10L)
            reading--
            ScannedPhoto(75, 1)
        }) { item, _ ->
            finished += item.key
            limit = 1
        }
        assertEquals(3, peak)
        assertEquals(9, finished.size)
        assertEquals(input.map { it.key }.toSet(), finished.toSet())
    }

    @Test
    fun estimateUsesOnlyAttemptsFromThisRunAndWaitsForEnoughSamples() {
        assertNull(scanSecondsLeft(4, 100, 5_000))
        assertNull(scanSecondsLeft(100, 10, 900))
        assertNull(scanSecondsLeft(100, 0, 2_000))
        assertEquals(20L, scanSecondsLeft(10, 100, 2_000))
        assertEquals(1L, scanSecondsLeft(10, 1, 2_000))
    }

    @Test
    fun hostProbeUsesTheSameScoreAndFingerprintOnTheSharedPixelFixture() {
        // TEST DATA from benchmark/ScanBenchmark.java. Bypass platform JPEG differences.
        val pixels = IntArray(512 * 384) { i ->
            val x = i % 512
            val y = i / 512
            val red = (x / 8 * 13 + y / 9 * 5) and 255
            val green = (x / 5 * 3 + y / 7 * 11) and 255
            val blue = (x xor y) and 255
            (255 shl 24) or (red shl 16) or (green shl 8) or blue
        }
        val result = PhotoQualityAnalyzer().analyze(512, 384, pixels)
        assertEquals(100, result.score)
        assertEquals(8127042914407061744L, result.dHash)
    }

    @Test
    fun resultsComeBackAsTheyWereSaved() {
        val scanned = mapOf("1:2" to ScannedPhoto(70, -5L, 1), "3:4" to ScannedPhoto(10, 9L))
        assertEquals(scanned, scanFromJson(scanned.toScanJson()))
        assertNull(scanFromJson("not a scan"))
    }
}
