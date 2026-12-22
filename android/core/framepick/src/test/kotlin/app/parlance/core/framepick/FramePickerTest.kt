package app.parlance.core.framepick

import app.parlance.core.framepick.GeneratedScreens.STEP
import app.parlance.core.framepick.GeneratedScreens.fade
import app.parlance.core.framepick.GeneratedScreens.feed
import app.parlance.core.framepick.GeneratedScreens.flat
import app.parlance.core.framepick.GeneratedScreens.patch
import app.parlance.core.framepick.GeneratedScreens.soften
import app.parlance.core.photoquality.ArgbImage
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. All pixels come from GeneratedScreens. Times are presentation microseconds. */
class FramePickerTest {
    private val screen = feed()
    private val next = feed(STEP)
    private val profile = feed(dark = true, seed = 120)

    private fun pick(vararg inputs: ArgbImage): PickResult {
        val picker = FramePicker()
        inputs.forEachIndexed { index, image -> picker.add(index.toLong(), image) }
        return picker.finish().also { assertEquals(inputs.size, it.received) }
    }

    private val PickResult.times get() = frames.map { it.timestampUs }

    @Test fun emptyStreamHasNothingToDecode() {
        val result = pick()
        assertTrue(result.frames.isEmpty())
        assertEquals(0, result.omitted)
    }

    @Test fun singleClearFrameKeepsItsExactTimestamp() {
        val picker = FramePicker()
        picker.add(9_007_199_254_740_993L, screen)
        val frame = picker.finish().frames.single()
        assertEquals(9_007_199_254_740_993L, frame.timestampUs)
        assertEquals(PickReason.SINGLE_FRAME, frame.reason)
        assertEquals(0, frame.segment)
        assertTrue(frame.flags.isEmpty())
    }

    @Test fun singleBlankFrameIsCounted() {
        val result = pick(flat())
        assertEquals(1, result.blurry)
        assertTrue(result.frames.isEmpty())
    }

    @Test fun staticScreenReturnsEarliestTie() {
        val result = pick(screen, screen, screen, screen)
        assertEquals(listOf(0L), result.times)
        assertEquals(3, result.sameStretch)
        assertEquals(PickReason.SETTLED, result.frames.single().reason)
    }

    @Test fun sharpestFrameInAPauseWins() {
        val result = pick(soften(screen, 20), screen, soften(screen, 10))
        assertEquals(listOf(1L), result.times)
        assertEquals(2, result.sameStretch)
    }

    @Test fun lastSampleCanBeSharpest() {
        val result = pick(soften(screen, 15), screen)
        assertEquals(listOf(1L), result.times)
    }

    @Test fun heavilyDefocusedScreenIsSkippedEvenWhenStill() {
        var blurred = screen
        repeat(7) { blurred = soften(blurred, 100) }
        val result = pick(blurred, blurred)
        assertTrue(result.frames.isEmpty())
        assertEquals(2, result.blurry)
    }

    @Test fun tinyInputIsSafelyRejectedForLackOfDetail() {
        val pixel = ArgbImage(1, 1, intArrayOf(0))
        assertEquals(2, pick(pixel, pixel).blurry)
    }

    @Test fun movingFramesDoNotBecomeScreenshots() {
        val result = pick(screen, screen, feed(25), feed(50), feed(90), next, next)
        assertEquals(listOf(0L, 5L), result.times)
        assertEquals(3, result.moving)
        assertTrue(result.frames.last().flags.isEmpty())
    }

    @Test fun continuousMotionHasNoConfirmedPause() {
        val result = pick(feed(0), feed(12), feed(24), feed(36))
        assertTrue(result.frames.isEmpty())
        assertEquals(4, result.moving)
    }

    @Test fun lastMovingFrameIsNotMistakenForAPause() {
        assertEquals(listOf(0L), pick(screen, screen, feed(40)).times)
    }

    @Test fun movingStartIsSkipped() {
        assertEquals(listOf(2L), pick(feed(10), feed(40), next, next).times)
    }

    @Test fun changingClockDoesNotCreateExtraFrames() {
        val earlier = patch(screen, 5, 2, 10, 5, 0)
        val later = patch(screen, 5, 2, 10, 5, 255)
        assertEquals(1, pick(earlier, later, earlier, later).frames.size)
    }

    @Test fun blinkingCursorDoesNotBreakAPause() {
        val cursor = patch(screen, 70, 84, 1, 9, 0)
        assertEquals(1, pick(screen, cursor, screen, cursor).frames.size)
    }

    @Test fun typingDotsDoNotCreateScreenshots() {
        val dot = patch(screen, 20, 162, 2, 2, 10)
        val two = patch(dot, 24, 162, 2, 2, 10)
        val three = patch(two, 28, 162, 2, 2, 10)
        assertEquals(1, pick(dot, two, three, dot, screen).frames.size)
    }

    @Test fun fadeBetweenPagesIsDiscarded() {
        val result = pick(
            screen, screen, fade(screen, 70), fade(screen, 35), flat(0),
            fade(profile, 25), fade(profile, 65), profile, profile,
        )
        assertEquals(listOf(0L, 7L), result.times)
        assertEquals(1, result.blurry)
        assertEquals(4, result.moving)
        assertEquals(PickReason.SCENE_CHANGE, result.frames.last().reason)
    }

    @Test fun onePercentFadeStepsDoNotLookLikePauses() {
        val picker = FramePicker()
        picker.add(0, screen)
        for (step in 0..100) picker.add(step + 1L, fade(screen, 100 - step))
        assertEquals(listOf(0L), picker.finish().times)
    }

    @Test fun slowFadeInToADarkScreenKeepsTheClearEnd() {
        val picker = FramePicker()
        for (step in 0..100) picker.add(step.toLong(), fade(profile, step))
        picker.add(101, profile)
        assertEquals(listOf(100L), picker.finish().times)
    }

    @Test fun largeMovingOverlayIsNotAScreenshot() {
        val result = pick(
            screen, screen, patch(screen, 3, 20, 75, 65, 32),
            patch(screen, 25, 80, 75, 65, 32), next, next,
        )
        assertEquals(listOf(0L, 4L), result.times)
        assertTrue(result.frames.last().flags.isEmpty())
    }

    @Test fun cutStartsANewSegmentWithoutAScrollGap() {
        val result = pick(screen, screen, profile, profile)
        assertEquals(listOf(0, 1), result.frames.map { it.segment })
        assertEquals(PickReason.SCENE_CHANGE, result.frames.last().reason)
        assertTrue(result.frames.last().flags.isEmpty())
    }

    @Test fun sizeChangeStartsNewSegment() {
        val rotated = feed(width = 192, height = 112)
        assertEquals(listOf(0, 1), pick(screen, screen, rotated, rotated).frames.map { it.segment })
    }

    @Test fun revisitingEarlierSceneDoesNotRepeatContent() {
        val result = pick(screen, screen, profile, profile, screen, screen)
        assertEquals(listOf(0L, 2L), result.times)
        assertEquals(1, result.duplicates)
    }

    @Test fun laterScreenAfterARevisitStillHasASceneBoundary() {
        val result = pick(screen, screen, profile, profile, screen, screen, next, next)
        assertEquals(listOf(0L, 2L, 6L), result.times)
        assertEquals(listOf(0, 1, 2), result.frames.map { it.segment })
    }

    @Test fun callerCanReuseOneDecodedBuffer() {
        val picker = FramePicker()
        val buffer = feed()
        picker.add(0, buffer)
        picker.add(1, buffer)
        next.pixels.copyInto(buffer.pixels)
        picker.add(2, buffer)
        picker.add(3, buffer)
        buffer.pixels.fill(0)
        assertEquals(listOf(0L, 2L), picker.finish().times)
    }

    @Test fun largeFramesUseSharedDownscaling() {
        val large = feed(width = 448, height = 768)
        assertEquals(1, pick(large, large).frames.size)
    }

    @Test fun descriptionsOmitTimesAndContent() {
        val picker = FramePicker()
        picker.add(987654321, screen)
        val result = picker.finish()
        assertEquals("PickedFrame(redacted)", result.frames.single().toString())
        assertEquals("PickResult(kept=1, omitted=0)", result.toString())
        assertFalse(picker.toString().contains("987654321"))
    }

    @Test fun outputContainsOnlySelectionMetadata() {
        val fields = PickedFrame::class.java.declaredFields.map { it.name }.toSet()
        assertEquals(setOf("timestampUs", "segment", "reason", "flags"), fields)
    }

    @Test fun finishingTwiceDoesNotDoubleCount() {
        val picker = FramePicker()
        picker.add(1, screen)
        assertSame(picker.finish(), picker.finish())
    }

    @Test(expected = IllegalStateException::class)
    fun inputAfterFinishIsRejected() {
        val picker = FramePicker()
        picker.finish()
        picker.add(0, screen)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeTimeIsRejected() { FramePicker().add(-1, screen) }

    @Test(expected = IllegalArgumentException::class)
    fun repeatedPresentationTimeIsRejected() {
        val picker = FramePicker()
        picker.add(10, screen)
        picker.add(10, next)
    }

    @Test fun outOfOrderInputLeavesStateIntact() {
        val picker = FramePicker()
        picker.add(6, screen)
        assertThrows(IllegalArgumentException::class.java) { picker.add(5, next) }
        picker.add(7, screen)
        assertEquals(listOf(6L), picker.finish().times)
    }
}
