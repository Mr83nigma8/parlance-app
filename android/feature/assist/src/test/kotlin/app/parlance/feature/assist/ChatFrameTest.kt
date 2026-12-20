package app.parlance.feature.assist

import app.parlance.core.common.ChatSource
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat-area frame's keys, rectangle and geometry (issue #61) at the Galaxy Z Fold8's sizes: the
 * cover screen 1248 × 1972 pixels at 420 dpi, the inner screen 1848 × 2448 at 400 dpi. The bars'
 * heights are made up.
 */
class ChatFrameTest {

    private val cover = Box(0, 0, 1248, 1972)
    private val coverArea = Box(0, 110, 1248, 1909)
    private val inner = Box(0, 0, 1848, 2448)
    private val innerArea = Box(0, 100, 1848, 2385)
    private val coverKind = ScreenKind(inner = false, landscape = false)
    private val innerKind = ScreenKind(inner = true, landscape = false)

    /** 96 dp on the cover screen. */
    private val minSize = 252

    @Test
    fun theCoverAndInnerScreensAreToldApartUprightAndSideways() {
        assertEquals(coverKind, ScreenKind.of(1248, 1972, 2.625f))
        assertEquals(ScreenKind(inner = false, landscape = true), ScreenKind.of(1972, 1248, 2.625f))
        assertEquals(innerKind, ScreenKind.of(1848, 2448, 2.5f))
        assertEquals(ScreenKind(inner = true, landscape = true), ScreenKind.of(2448, 1848, 2.5f))
        // The taller Fold8 Ultra's screens too (sizes rounded).
        assertEquals(coverKind, ScreenKind.of(1080, 2520, 2.75f))
        assertEquals(innerKind, ScreenKind.of(2000, 2200, 2.625f))
        assertEquals(listOf("cover-portrait", "inner-landscape"), listOf(coverKind.storageName, ScreenKind(true, true).storageName))
    }

    @Test
    fun eachAppAndWebsiteHasItsOwnFrameOnEachScreen() {
        // Invented website and app (issue #61).
        val site = ChatSource("com.android.chrome", "nightowl-social.example")
        val app = ChatSource("com.example.chat", appName = "Example Chat")

        assertEquals("inner-portrait|site:nightowl-social.example", FrameKey.of(site, innerKind).storageName)
        assertEquals("cover-portrait|app:com.example.chat", FrameKey.of(app, coverKind).storageName)
        assertEquals("A browser whose website isn't known", "cover-portrait|app:com.android.chrome", FrameKey.of(ChatSource("com.android.chrome"), coverKind).storageName)
        assertNotEquals(FrameKey.of(site, coverKind), FrameKey.of(site, innerKind))
        assertFalse(FrameKey.of(site, coverKind).toString().contains("nightowl"))
    }

    @Test
    fun aFrameIsKeptAsSharesOfTheScreen() {
        val box = Box(40, 300, 1208, 1700)

        val rect = FrameRect.of(box, cover)!!

        assertEquals("0.0321,0.1521,0.9679,0.8621", rect.encode())
        val back = FrameRect.decode(rect.encode())!!.toBox(cover)
        assertTrue("$back", abs(back.left - box.left) <= 1 && abs(back.top - box.top) <= 1)
        assertTrue("$back", abs(back.right - box.right) <= 1 && abs(back.bottom - box.bottom) <= 1)
        for (bad in listOf(null, "", "0.1,0.2,0.3", "a,b,c,d", "0.5,0.5,0.4,0.9", "0,0,1.5,1", "0.1,0.2,0.3,0.4,0.5", "NaN,0,1,1")) {
            assertNull(bad, FrameRect.decode(bad))
        }
        assertNull(FrameRect.of(box, Box(0, 0, 0, 0)))
    }

    @Test
    fun theFirstFrameIsWhereParlanceFoundTheChatOrTheMiddleOfTheScreen() {
        val conversation = Box(0, 250, 1248, 1750)

        assertEquals(conversation, ChatFrameGeometry.startingFrame(coverArea, conversation, minSize))
        val middle = ChatFrameGeometry.startingFrame(coverArea, null, minSize)
        assertTrue("$middle", coverArea.contains(middle) && middle.top > coverArea.top && middle.bottom < coverArea.bottom)
        assertEquals("A tiny list is no starting point", middle, ChatFrameGeometry.startingFrame(coverArea, Box(0, 250, 100, 300), minSize))
        assertTrue(innerArea.contains(ChatFrameGeometry.startingFrame(innerArea, null, minSize)))
    }

    @Test
    fun cornersSidesAndTheMiddleAreBigTargets() {
        val frame = Box(100, 400, 1100, 1600)
        val reach = 94 // 36 dp on the cover screen: a 72 dp target for a thumb.

        assertEquals(FrameHandle.TOP_LEFT, ChatFrameGeometry.hit(frame, 100 - 80, 400 + 60, reach))
        assertEquals(FrameHandle.BOTTOM_RIGHT, ChatFrameGeometry.hit(frame, 1100 + 90, 1600 - 90, reach))
        assertEquals(FrameHandle.LEFT, ChatFrameGeometry.hit(frame, 100 - 60, 1000, reach))
        assertEquals(FrameHandle.RIGHT, ChatFrameGeometry.hit(frame, 1100 + 30, 1000, reach))
        assertEquals(FrameHandle.TOP, ChatFrameGeometry.hit(frame, 600, 400 + 40, reach))
        assertEquals(FrameHandle.BOTTOM, ChatFrameGeometry.hit(frame, 600, 1600 + 70, reach))
        assertEquals(FrameHandle.MOVE, ChatFrameGeometry.hit(frame, 600, 1000, reach))
        assertNull(ChatFrameGeometry.hit(frame, 600, 200, reach))
    }

    @Test
    fun draggingResizesWithinTheScreenAndNeverBelowTheSmallestSize() {
        val frame = Box(100, 400, 1100, 1600)

        assertEquals(Box(100, 400, 900, 1300), ChatFrameGeometry.drag(frame, FrameHandle.BOTTOM_RIGHT, -200, -300, coverArea, minSize))
        assertEquals(
            "Past the opposite corner, it stops at the smallest size",
            Box(100, 400, 100 + minSize, 400 + minSize),
            ChatFrameGeometry.drag(frame, FrameHandle.BOTTOM_RIGHT, -2000, -2000, coverArea, minSize),
        )
        assertEquals("It stops at the bars", Box(0, 110, 1100, 1600), ChatFrameGeometry.drag(frame, FrameHandle.TOP_LEFT, -500, -900, coverArea, minSize))
        assertEquals(Box(100, 400, 1100, 1800), ChatFrameGeometry.drag(frame, FrameHandle.BOTTOM, 999, 200, coverArea, minSize))
        assertEquals("Moving keeps its size on screen", Box(248, 709, 1248, 1909), ChatFrameGeometry.drag(frame, FrameHandle.MOVE, 900, 900, coverArea, minSize))
    }

    @Test
    fun aRememberedFrameFitsAfterAFoldOrRotation() {
        assertEquals(coverArea, ChatFrameGeometry.fit(inner, coverArea, minSize))
        assertEquals(Box(948, 1509, 1248, 1909), ChatFrameGeometry.fit(Box(1500, 2000, 1800, 2400), coverArea, minSize))
        assertEquals(Box(100, 400, 1100, 1600), ChatFrameGeometry.fit(Box(100, 400, 1100, 1600), coverArea, minSize))
    }

    @Test
    fun theButtonsGoWhereTheFrameIsNot() {
        assertFalse(ChatFrameGeometry.barOnTop(Box(0, 300, 1248, 1300), coverArea, 300, 31))
        assertTrue(ChatFrameGeometry.barOnTop(Box(0, 800, 1248, 1900), coverArea, 300, 31))
        assertFalse("No room at the top either: they stay at the bottom", ChatFrameGeometry.barOnTop(coverArea, coverArea, 300, 31))
    }

    @Test
    fun aFrameOverTheWholeScreenLeavesFindingTheChatToParlance() {
        assertTrue(ChatFrameGeometry.coversWhole(coverArea, coverArea))
        assertTrue(ChatFrameGeometry.coversWhole(Box(0, 120, 1248, 1900), coverArea))
        assertFalse(ChatFrameGeometry.coversWhole(Box(0, 300, 1248, 1700), coverArea))
    }

    @Test
    fun screenshotsAreCutToTheFrame() {
        val frame = Box(40, 300, 1208, 1700)

        assertEquals(frame, ChatFrameGeometry.cropFor(frame, cover, coverArea, 1248, 1972))
        assertNull("Only an app was shared, at another size", ChatFrameGeometry.cropFor(frame, cover, coverArea, 1000, 1972))
        assertNull("The whole screen is read whole", ChatFrameGeometry.cropFor(coverArea, cover, coverArea, 1248, 1972))
        val innerFrame = Box(924, 200, 1848, 2300)
        assertEquals(innerFrame, ChatFrameGeometry.cropFor(innerFrame, inner, innerArea, 1848, 2448))
    }
}
