package app.parlance.prototype.assist

import app.parlance.prototype.assist.BubblePlacement.Position
import app.parlance.prototype.assist.BubblePlacement.Side
import app.parlance.prototype.assist.BubblePlacement.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class BubblePlacementTest {

    /** One state of the Galaxy Z Fold8's display: pixels, density and status and navigation bar heights. */
    private data class Screen(val name: String, val width: Int, val height: Int, val density: Double, val top: Int, val bottom: Int) {
        val area: Box get() = Box(0, top, width, height - bottom)
        val bubble: Int get() = (56 * density).roundToInt()
        val margin: Int get() = (8 * density).roundToInt()
    }

    // Cover screen 1248 × 1972 px (about 475 × 751 dp); inner screen 1848 × 2448 px (about 739 × 979 dp).
    private val coverPortrait = Screen("cover, portrait", 1248, 1972, 2.625, top = 110, bottom = 63)
    private val coverLandscape = Screen("cover, landscape", 1972, 1248, 2.625, top = 110, bottom = 63)
    private val innerPortrait = Screen("inner, portrait", 1848, 2448, 2.5, top = 100, bottom = 60)
    private val innerLandscape = Screen("inner, landscape", 2448, 1848, 2.5, top = 100, bottom = 60)
    private val screens = listOf(coverPortrait, coverLandscape, innerPortrait, innerLandscape)

    private fun assertFullyOnScreen(screen: Screen, position: Position) {
        val bubble = Box(position.x, position.y, position.x + screen.bubble, position.y + screen.bubble)
        assertTrue("${screen.name}: bubble $bubble must be inside ${screen.area}", screen.area.contains(bubble))
    }

    @Test
    fun theScreenSizesMatchTheFold8() {
        assertEquals(475, (coverPortrait.width / coverPortrait.density).roundToInt())
        assertEquals(751, (coverPortrait.height / coverPortrait.density).roundToInt())
        assertEquals(739, (innerPortrait.width / innerPortrait.density).roundToInt())
        assertEquals(979, (innerPortrait.height / innerPortrait.density).roundToInt())
    }

    @Test
    fun everyDockedSpotIsFullyOnScreenOnBothScreensInBothOrientations() {
        for (screen in screens) {
            for (side in Side.entries) {
                for (share in listOf(0.0, 0.25, 0.5, 0.75, 1.0)) {
                    assertFullyOnScreen(screen, BubblePlacement.place(Spot(side, share), screen.bubble, screen.bubble, screen.area, screen.margin))
                }
            }
        }
    }

    @Test
    fun foldingUnfoldingAndRotatingKeepTheBubbleOnScreenOnTheSameEdgeAtTheSameHeight() {
        for (from in screens) {
            val drops = listOf(Position(0, 0), Position(from.width, from.height), Position(from.width / 2 + 1, from.height / 3), Position(-500, 99_999))
            for (drop in drops) {
                val spot = BubblePlacement.dock(drop.x, drop.y, from.bubble, from.bubble, from.area)
                for (to in screens) {
                    val placed = BubblePlacement.place(spot, to.bubble, to.bubble, to.area, to.margin)
                    assertFullyOnScreen(to, placed)
                    val expectedX = if (spot.side == Side.LEFT) to.area.left + to.margin else to.area.right - to.bubble - to.margin
                    assertEquals("${from.name} to ${to.name}: same edge", expectedX, placed.x)
                    val share = (placed.y - to.area.top).toDouble() / (to.area.height - to.bubble)
                    assertTrue("${from.name} to ${to.name}: same height", abs(share - spot.heightShare) < 0.01)
                }
            }
        }
    }

    @Test
    fun foldingPullsAnInnerScreenPositionBackOntoTheCoverScreen() {
        val cover = coverPortrait
        val position = BubblePlacement.clamp(1700, 2300, cover.bubble, cover.bubble, cover.area)
        assertEquals(Position(cover.width - cover.bubble, cover.height - cover.bottom - cover.bubble), position)
        assertFullyOnScreen(cover, position)
    }

    @Test
    fun clampKeepsTheBubbleClearOfTheStatusBar() {
        val position = BubblePlacement.clamp(-40, -40, innerLandscape.bubble, innerLandscape.bubble, innerLandscape.area)
        assertEquals(Position(0, innerLandscape.top), position)
    }

    @Test
    fun aBubbleTooBigForTheAreaIsPinnedToItsTopLeft() {
        assertEquals(Position(10, 20), BubblePlacement.clamp(500, 500, 147, 147, Box(10, 20, 60, 70)))
    }

    @Test
    fun dropsSettleOnTheNearerEdge() {
        val cover = coverPortrait
        assertEquals(Side.LEFT, BubblePlacement.dock(300, 800, cover.bubble, cover.bubble, cover.area).side)
        assertEquals(Side.RIGHT, BubblePlacement.dock(700, 800, cover.bubble, cover.bubble, cover.area).side)
        assertEquals(0.0, BubblePlacement.dock(700, -100, cover.bubble, cover.bubble, cover.area).heightShare, 0.0)
        assertEquals(1.0, BubblePlacement.dock(700, 9_999, cover.bubble, cover.bubble, cover.area).heightShare, 0.0)
    }

    @Test
    fun theHideTargetSitsAboveTheNavigationBarAndCatchesDrops() {
        val cover = coverPortrait
        val target = BubblePlacement.dismissTarget(cover.area, (72 * cover.density).roundToInt(), (40 * cover.density).roundToInt())
        assertTrue(cover.area.contains(target))
        assertEquals(cover.area.centerX, target.centerX)

        val half = cover.bubble / 2
        val onTarget = Box(target.centerX - half, target.centerY - half, target.centerX - half + cover.bubble, target.centerY - half + cover.bubble)
        assertTrue(BubblePlacement.isOverTarget(onTarget, target))
        val topLeft = Box(0, cover.top, cover.bubble, cover.top + cover.bubble)
        assertFalse(BubblePlacement.isOverTarget(topLeft, target))
    }
}
