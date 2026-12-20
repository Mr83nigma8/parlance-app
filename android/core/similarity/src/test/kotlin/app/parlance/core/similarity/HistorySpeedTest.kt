package app.parlance.core.similarity

import javax.crypto.KeyGenerator
import kotlin.system.measureNanoTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. Ten fresh drafts, 1,000 precomputed signatures and no early exact hits. */
class HistorySpeedTest {
    @Test fun tenDraftsAgainstAThousandSavedOpeners() {
        val engine = ReplySimilarity(KeyGenerator.getInstance("HmacSHA256").generateKey())
        val history = List(1_000) { engine.signature("What was your favorite trail on trip $it? 🥾") }
        val drafts = List(10) { "Would you join me for the number $it coffee tasting downtown? ☕" }
        fun scan() {
            for (draft in drafts) assertEquals(Repeat.DIFFERENT, engine.check(draft, history))
        }

        // Include draft normalization and signing. Warm up the JVM and avoid one-off scheduling noise.
        repeat(8) { scan() }
        val median = List(11) { measureNanoTime { scan() } }.sorted()[5]
        assertTrue("Median full scan took $median ns", median < 20_000_000L)
    }
}
