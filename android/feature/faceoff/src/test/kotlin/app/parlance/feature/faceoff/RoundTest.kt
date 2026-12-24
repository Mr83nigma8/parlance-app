package app.parlance.feature.faceoff

import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. No real photos or ratings. */
class RoundTest {
    @Test
    fun tiesGiveNeitherPhotoEvidenceAndUndoRestoresTheExactPair() {
        val start = Round(4, Purpose.MAIN, false)
        val pair = start.analyze().next!!
        val tie = start.pick(pair, null)
        assertTrue(tie.analyze().ranked.isEmpty())
        assertEquals(pair, tie.undo().analyze().next)
        assertEquals(5, tie.remaining)
        assertNotEquals(pair, tie.analyze().next)
        val decisive = start.pick(pair, pair.second)
        assertEquals(pair.second, decisive.analyze().ranked.first())
        assertTrue(decisive.analyze().incomplete)
    }

    @Test
    fun everyPairOnceAndNoEarlyFriendExit() {
        var round = Round(5, Purpose.ACTIVITY, true)
        assertTrue(runCatching { round.finish(0) }.isFailure)
        val seen = mutableSetOf<Pair<Int, Int>>()
        repeat(10) {
            val pair = round.analyze().next!!
            assertTrue(seen.add(pair))
            round = round.pick(pair, pair.first)
        }
        assertFalse(round.locked)
        assertEquals(0, round.remaining)
        assertNull(round.analyze().next)
        val ranking = round.finish(0)
        assertEquals(5, ranking.order.size)
        assertEquals(1, ranking.order.first())
    }

    @Test
    fun invalidCountsAndUnrelatedWinnersAreRejected() {
        for (count in listOf(2, 21)) assertTrue(runCatching { Round(count, Purpose.MAIN, false) }.isFailure)
        assertTrue(runCatching { Pick(1, 2, 3) }.isFailure)
        assertEquals(190, Round(20, Purpose.SOCIAL, false).remaining)
    }
}
