package app.parlance.core.framepick

import kotlin.system.measureNanoTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. A generated 512 x 512 scroll with motion, pauses and a rewind. */
class FramePickerSpeedTest {
    @Test fun processingStaysBelowTenMillisecondsPerFrame() {
        val offsets = listOf(0, 0, 70, 140, 210, 280, 350, 350, 420, 490, 560, 630, 700, 700, 350, 350)
        val inputs = offsets.map { GeneratedScreens.feed(it, width = 512, height = 512) }
        fun scan() {
            val picker = FramePicker()
            inputs.forEachIndexed { i, image -> picker.add(i * 100_000L, image) }
            val result = picker.finish()
            assertEquals(inputs.size, result.received)
            assertEquals(3, result.frames.size)
            assertEquals(1, result.duplicates)
        }

        // Time selection including finish, excluding test-image generation and JVM warm-up.
        repeat(3) { scan() }
        val median = List(5) { measureNanoTime { scan() } / inputs.size }.sorted()[2]
        assertTrue("Median per-frame processing time was $median ns", median < 10_000_000L)
    }
}
