package app.parlance.core.framepick

import app.parlance.core.framepick.GeneratedScreens.STEP
import app.parlance.core.framepick.GeneratedScreens.VIEW
import app.parlance.core.framepick.GeneratedScreens.feed
import app.parlance.core.framepick.GeneratedScreens.flat
import app.parlance.core.framepick.GeneratedScreens.patch
import app.parlance.core.photoquality.ArgbImage
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. Each generated feed offset is a pause sampled twice, 100 ms apart. */
class CoverageTest {
    private fun pauses(offsets: List<Int>, limit: Int = 30): PickResult {
        val picker = FramePicker(limit)
        for ((i, offset) in offsets.withIndex()) {
            val frame = feed(offset)
            picker.add(i * 200_000L, frame)
            picker.add(i * 200_000L + 100_000, frame)
        }
        return picker.finish().also { assertEquals(offsets.size * 2, it.received) }
    }

    private val PickResult.indices get() = frames.map { (it.timestampUs / 200_000L).toInt() }
    private val PickedFrame.gap get() = FrameFlag.GAP in flags
    private fun rows(offset: Int) = Sample.read(0, feed(offset)).rows

    @Test fun estimatesSmallShiftsDespiteRepeatingLineSpacing() {
        val start = rows(0)
        for (delta in listOf(1, 2, 3, 15, 18, 21)) assertEquals(delta, start.shiftTo(rows(delta)))
    }

    @Test fun backwardsShiftsAreNegative() {
        val start = rows(0)
        for (delta in listOf(3, 21, 60, STEP)) assertEquals(-delta, rows(delta).shiftTo(start))
    }

    @Test fun shortOverlapIsEnoughToIdentifyARealScroll() {
        assertEquals(140, rows(0).shiftTo(rows(140)))
    }

    @Test fun blankRowsProvideNoEvidenceOfMovement() {
        val blank = Sample.read(0, flat()).rows
        assertNull(blank.shiftTo(blank))
    }

    @Test fun offScreenJumpHasNoReliableOffset() {
        assertNull(rows(0).shiftTo(rows(260)))
    }

    @Test fun slowScrollUsesOverlappingPausesInsteadOfEveryStop() {
        val stops = (0..390 step 13).toList()
        val result = pauses(stops)
        assertEquals(listOf(0, 10, 20, 30), result.indices)
        assertEquals(27, result.overlap)
        assertEquals(0, result.leftOut)
        assertTrue(result.frames.none { it.gap })
        for ((a, b) in result.indices.zipWithNext()) {
            val overlap = 1.0 - (stops[b] - stops[a]).toDouble() / VIEW
            assertTrue(overlap in 0.15..0.30)
        }
    }

    @Test fun slowReverseScrollCoversTheSameRange() {
        val result = pauses((390 downTo 0 step 13).toList())
        assertEquals(listOf(0, 10, 20, 30), result.indices)
        assertTrue(result.frames.none { it.gap })
    }

    @Test fun preservesTailEvenWhenShorterThanTarget() {
        val result = pauses(listOf(0, STEP, STEP + 32))
        assertEquals(listOf(0, 1, 2), result.indices)
        assertEquals(PickReason.SCROLL, result.frames.last().reason)
    }

    @Test fun shortScrollKeepsBothEnds() {
        assertEquals(listOf(0, 2), pauses(listOf(0, 30, 60)).indices)
    }

    @Test fun distinctTurnIsNotThinnedAway() {
        assertEquals(listOf(0, 1, 2), pauses(listOf(0, 90, 35)).indices)
    }

    @Test fun scrollBackDropsAlreadySeenScreens() {
        val result = pauses(listOf(0, STEP, 0, STEP, 2 * STEP))
        assertEquals(listOf(0, 1, 4), result.indices)
        assertEquals(2, result.duplicates)
        assertTrue(result.frames.none { it.gap })
    }

    @Test fun scrollBackWithChangedClockIsStillADuplicate() {
        val picker = FramePicker()
        val images = listOf(feed(), feed(STEP), patch(feed(), 4, 1, 10, 4, 255))
        images.forEachIndexed { i, frame ->
            picker.add(i * 2L, frame)
            picker.add(i * 2L + 1, frame)
        }
        val result = picker.finish()
        assertEquals(1, result.duplicates)
        assertEquals(2, result.frames.size)
    }

    @Test fun fastScrollFlagsTheFollowingPickOnly() {
        val result = pauses(listOf(0, 260, 260 + STEP))
        assertEquals(listOf(false, true, false), result.frames.map { it.gap })
        assertEquals(listOf(0, 0, 0), result.frames.map { it.segment })
    }

    @Test fun insufficientOverlapIsFlaggedConservatively() {
        val result = pauses(listOf(0, 149))
        assertTrue(result.frames.last().gap)
    }

    @Test fun consecutiveMovingSamplesCannotHideAnUncoveredJump() {
        val picker = FramePicker()
        listOf(0, 0, 60, 120, 180, 240, 240).forEachIndexed { i, offset ->
            picker.add(i.toLong(), feed(offset))
        }
        val result = picker.finish()
        assertEquals(2, result.frames.size)
        assertEquals(3, result.moving)
        assertTrue(result.frames.last().gap)
    }

    @Test fun limitDefaultsToThirtyAndReportsOverflow() {
        val picker = FramePicker()
        for (i in 0 until 34) {
            val frame = feed(i * STEP)
            picker.add(i * 2L, frame)
            picker.add(i * 2L + 1, frame)
        }
        val result = picker.finish()
        assertEquals(30, result.frames.size)
        assertEquals(4, result.leftOut)
        assertEquals(68, result.received)
        assertEquals(0L, result.frames.first().timestampUs)
        assertEquals(66L, result.frames.last().timestampUs)
    }

    @Test fun capSpreadsChoicesAcrossTheRecording() {
        val result = pauses((0..12).map { it * STEP }, limit = 4)
        assertEquals(listOf(0, 4, 8, 12), result.indices)
        assertEquals(9, result.leftOut)
    }

    @Test fun capMakesNewHolesVisible() {
        val result = pauses((0..6).map { it * STEP }, limit = 3)
        assertEquals(listOf(false, true, true), result.frames.map { it.gap })
    }

    @Test fun budgetPreservesSceneStartsWhenPossible() {
        val picker = FramePicker(3)
        val images = listOf(feed(), feed(STEP), feed(dark = true), feed(STEP, dark = true), feed(260, dark = true))
        images.forEachIndexed { i, image ->
            picker.add(i * 2L, image)
            picker.add(i * 2L + 1, image)
        }
        val result = picker.finish()
        assertEquals(listOf(0L, 4L, 8L), result.frames.map { it.timestampUs })
        assertEquals(PickReason.SCENE_CHANGE, result.frames[1].reason)
        assertFalse(result.frames[1].gap)
        assertEquals(2, result.leftOut)
    }

    @Test fun aLongLastSceneCannotCrowdOutAShortMiddleScene() {
        val picker = FramePicker(3)
        val images = listOf(feed(), feed(dark = true), feed(260), feed(390), feed(520))
        images.forEachIndexed { i, image ->
            picker.add(i * 2L, image)
            picker.add(i * 2L + 1, image)
        }
        val result = picker.finish()
        assertEquals(listOf(0L, 2L, 8L), result.frames.map { it.timestampUs })
        assertEquals(listOf(0, 1, 2), result.frames.map { it.segment })
        assertEquals(2, result.leftOut)
    }

    @Test fun moreScenesThanSlotsKeepsBothEnds() {
        val picker = FramePicker(2)
        for (i in 0..4) {
            val image = feed(i * STEP, dark = i % 2 == 1)
            picker.add(i * 2L, image)
            picker.add(i * 2L + 1, image)
        }
        val result = picker.finish()
        assertEquals(listOf(0L, 8L), result.frames.map { it.timestampUs })
        assertEquals(3, result.leftOut)
        assertFalse(result.frames.last().gap)
    }

    @Test fun oneSlotRetainsTheOpeningPause() {
        val result = pauses(listOf(0, STEP, STEP * 2), limit = 1)
        assertEquals(listOf(0), result.indices)
        assertEquals(2, result.leftOut)
    }

    @Test fun noOverflowWhenBudgetExactlyFits() {
        val result = pauses(listOf(0, STEP, STEP * 2), limit = 3)
        assertEquals(0, result.leftOut)
        assertEquals(3, result.frames.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroBudgetIsInvalid() { FramePicker(0) }

    @Test(expected = IllegalArgumentException::class)
    fun negativeBudgetIsInvalid() { FramePicker(-1) }

    @Test fun deterministicOnReplay() {
        val stops = listOf(0, 55, STEP, 260, STEP, 260, 610, 650)
        assertEquals(pauses(stops, 3).frames, pauses(stops, 3).frames)
    }

    @Test fun everyOmissionHasExactlyOneExplanation() {
        val picker = FramePicker(2)
        val inputs = mutableListOf<ArgbImage>()
        fun pause(offset: Int) {
            val image = feed(offset)
            inputs.add(image)
            inputs.add(image)
        }
        inputs.add(flat())
        pause(0)
        pause(60)
        pause(STEP)
        inputs.add(feed(170))
        pause(260)
        pause(STEP)
        inputs.forEachIndexed { n, frame -> picker.add(n.toLong(), frame) }
        val result = picker.finish()
        assertEquals(inputs.size, result.received)
        assertEquals(2, result.frames.size)
        assertEquals(1, result.blurry)
        assertEquals(1, result.moving)
        assertEquals(5, result.sameStretch)
        assertEquals(1, result.duplicates)
        assertEquals(1, result.overlap)
        assertEquals(1, result.leftOut)
    }
}
