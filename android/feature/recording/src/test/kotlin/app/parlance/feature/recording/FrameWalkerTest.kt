package app.parlance.feature.recording

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Which frame counts at a moment. TEST DATA: each frame is one plain color. Real decoding needs the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FrameWalkerTest {
    private class Stream(private val times: List<Long>, private val keyFrames: Set<Long>) : FrameStream {
        var at = 0
        var seeks = 0
        var read = 0
        var held = 0
        var mostHeld = 0

        override fun next(): HeldFrame? {
            val index = at.takeIf { it < times.size } ?: return null
            at++
            read++
            held++
            mostHeld = maxOf(mostHeld, held)
            return object : HeldFrame {
                override val timeUs = times[index] * 1_000
                private var released = false
                override fun render(width: Int, height: Int): Bitmap {
                    check(!released)
                    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color(index)) }
                }

                override fun release() {
                    check(!released)
                    released = true
                    held--
                }
            }
        }

        override fun seek(timeUs: Long) {
            assertEquals("Held frames go back first", 0, held)
            seeks++
            at = times.indexOfLast { it * 1_000 <= timeUs && it in keyFrames }.coerceAtLeast(0)
        }
    }

    private fun FrameWalker.indexAt(ms: Long): Int {
        val frame = checkNotNull(frameAt(ms * 1_000, 4, 4))
        return (frame.getPixel(0, 0) and 0xFF).also { frame.recycle() }
    }

    /** The recorder saved nothing between 1 and 4 seconds, while he was reading. */
    @Test
    fun aStillScreenIsTheFrameBeforeItNeverTheScrollAfterIt() {
        val stream = Stream(listOf(0, 500, 1_000, 4_000, 4_016, 4_033), setOf(0))
        val walker = FrameWalker(stream)
        assertEquals(listOf(0, 1, 2, 2, 2, 2, 5), listOf<Long>(0, 700, 1_000, 2_000, 3_000, 3_999, 9_000).map { walker.indexAt(it) })
        assertEquals("Read once, in order", 6, stream.read)
        assertEquals(0, stream.seeks)
        assertTrue("Held ${stream.mostHeld}", stream.mostHeld <= 2)
        walker.forget()
        assertEquals(0, stream.held)
    }

    @Test
    fun goingBackAndJumpingAheadLandOnTheSameFrames() {
        val times = (0L..60_000 step 100).toList()
        val stream = Stream(times, times.filter { it % 2_000 == 0L }.toSet())
        val walker = FrameWalker(stream)
        for (ms in listOf<Long>(150, 30_050, 30_150, 1_990, 59_999, 60_000, 0)) assertEquals("At $ms", (ms / 100).toInt() and 0xFF, walker.indexAt(ms))
        assertTrue("Read ${stream.read}", stream.read < 150)
    }

    @Test
    fun beforeTheFirstFrameItIsTheFirstFrame() {
        val walker = FrameWalker(Stream(listOf(200, 400), setOf(200)))
        assertEquals(listOf(0, 0, 1), listOf<Long>(0, 100, 400).map { walker.indexAt(it) })
        assertEquals(null, FrameWalker(Stream(emptyList(), emptySet())).frameAt(0, 4, 4))
    }

    /** A stored picture 3 wide and 2 tall, numbered row by row, after each turn. */
    @Test
    fun sidewaysVideosAreTurnedUpright() {
        fun turned(rotation: Int): List<Int> {
            val width = if (rotation % 180 == 0) 3 else 2
            val out = IntArray(6)
            for (down in 0 until 2) for (across in 0 until 3) out[uprightIndex(across, down, width, 6 / width, rotation)] = down * 3 + across
            return out.toList()
        }
        assertEquals(listOf(0, 1, 2, 3, 4, 5), turned(0))
        assertEquals(listOf(3, 0, 4, 1, 5, 2), turned(90))
        assertEquals(listOf(5, 4, 3, 2, 1, 0), turned(180))
        assertEquals(listOf(2, 5, 1, 4, 0, 3), turned(270))
    }

    private companion object {
        fun color(index: Int) = (0xFF shl 24) or (index and 0xFF)
    }
}
