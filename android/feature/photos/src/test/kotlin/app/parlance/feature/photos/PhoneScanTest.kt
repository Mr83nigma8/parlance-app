package app.parlance.feature.photos

import android.net.Uri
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
    fun resultsComeBackAsTheyWereSaved() {
        val scanned = mapOf("1:2" to ScannedPhoto(70, -5L, 1), "3:4" to ScannedPhoto(10, 9L))
        assertEquals(scanned, scanFromJson(scanned.toScanJson()))
        assertNull(scanFromJson("not a scan"))
    }
}
