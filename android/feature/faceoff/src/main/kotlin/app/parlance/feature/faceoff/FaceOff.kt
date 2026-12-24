package app.parlance.feature.faceoff

import app.parlance.core.ratings.HeadToHeadPick
import app.parlance.core.ratings.RatingsEngine
import app.parlance.core.ratings.RankingStatus
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
internal enum class Purpose { MAIN, FULL_BODY, EVERYDAY, ACTIVITY, TRAVEL, SOCIAL }

@Serializable
internal data class Pick(val first: Int, val second: Int, val winner: Int?) {
    init { require(first < second && (winner == null || winner == first || winner == second)) }
}

@Serializable
internal data class Round(
    val count: Int,
    val purpose: Purpose,
    val friend: Boolean,
    val picks: List<Pick> = emptyList(),
    val id: String = UUID.randomUUID().toString(),
) {
    init {
        require(count in 3..20 && UUID.fromString(id).toString() == id)
        require(picks.all { it.first >= 1 && it.second <= count })
        require(picks.distinctBy { it.first to it.second }.size == picks.size)
    }

    val remaining get() = count * (count - 1) / 2 - picks.size
    val locked get() = friend && remaining > 0
    override fun toString() = "Round()"

    fun pick(pair: Pair<Int, Int>, winner: Int?): Round {
        require(pair == analyze().next)
        return copy(picks = picks + Pick(pair.first, pair.second, winner))
    }

    fun undo() = copy(picks = picks.dropLast(1))

    fun analyze(): Result {
        // A tie closes a pair but adds no fabricated wins, losses or AI ratings.
        val decisive = picks.mapNotNull { pick ->
            val winner = pick.winner ?: return@mapNotNull null
            val other = if (winner == pick.first) pick.second else pick.first
            HeadToHeadPick(winner.toString(), other.toString(), purpose.name)
        }
        val report = RatingsEngine.analyze(emptyList(), decisive, purpose.name, maxNextComparisons = count * count)
        val done = picks.map { it.first to it.second }.toSet()
        val ranked = report.rankedPhotos.map { it.photoId.toInt() }
        val options = buildList {
            for (a in 1..count) for (b in a + 1..count) if ((a to b) !in done) add(a to b)
        }
        // The engine knows only photos with a decisive pick. Introduce the others first.
        val next = options.firstOrNull { (a, b) -> a !in ranked || b !in ranked }
            ?: report.nextComparisons.asSequence().map {
                val a = it.photoA.toInt()
                val b = it.photoB.toInt()
                minOf(a, b) to maxOf(a, b)
            }.firstOrNull { it !in done } ?: options.firstOrNull()
        return Result(next, ranked, report.status == RankingStatus.NOT_ENOUGH_DATA || ranked.size < count)
    }

    fun finish(at: Long): Ranking {
        check(!locked)
        return Ranking(at, purpose, count, analyze().ranked, picks.count { it.winner != null })
    }
}

internal class Result(val next: Pair<Int, Int>?, val ranked: List<Int>, val incomplete: Boolean)

@Serializable
internal data class Ranking(val at: Long, val purpose: Purpose, val count: Int, val order: List<Int>, val decisions: Int) {
    override fun toString() = "Ranking()"
}

@Serializable
internal data class Archive(val active: Round? = null, val rankings: List<Ranking> = emptyList()) {
    override fun toString() = "Archive()"
}
