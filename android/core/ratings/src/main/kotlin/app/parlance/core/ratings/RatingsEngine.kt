package app.parlance.core.ratings

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Combines repeated AI photo-craft ratings and head-to-head picks into a fair ranking for X Lab (§18).
 *
 * ### Consensus & disagreement thresholds
 * - When a criterion has **5 or more runs**, the single lowest and single highest scores are
 *   trimmed as outliers before computing the median and spread.
 * - [DISAGREEMENT_SPREAD_THRESHOLD] (`2.5` points on the 1–10 scale): if `runCount >= 2` and the
 *   effective spread (`max - min` after trimming when applicable) is at least `2.5`, the criterion
 *   is flagged with `disagreement = true`.
 *
 * ### Bradley–Terry ranking
 * - Head-to-head picks are fitted via the iterative MM Bradley–Terry algorithm with a gentle
 *   Laplace prior (`PRIOR_WEIGHT = 0.25` pseudo-wins and pseudo-losses against an average opponent)
 *   so undefeated or zero-win photos stay finite and well-ordered.
 * - Strengths are mapped to a 1–10 scale via `1 + 9 * (s / (s + 1))` (where geometric mean
 *   strength is normalized to `1.0`, mapping an average photo to `5.5`).
 * - When both AI ratings and head-to-head picks are available for a photo, they are combined with
 *   a dynamic head-to-head weight up to `0.45` as comparisons accumulate.
 * - If fewer than 2 photos have usable evidence, [RatingsReport.status] is
 *   [RankingStatus.NOT_ENOUGH_DATA] instead of guessing.
 */
object RatingsEngine {
    const val OUTLIER_TRIM_MIN_RUNS: Int = 5
    const val DISAGREEMENT_SPREAD_THRESHOLD: Double = 2.5
    const val FEEDBACK_IMPROVE_THRESHOLD: Double = 6.0
    const val FEEDBACK_STRENGTH_THRESHOLD: Double = 8.0

    private const val BT_PRIOR_WEIGHT: Double = 0.25
    private const val BT_MAX_ITERATIONS: Int = 200
    private const val BT_TOLERANCE: Double = 1e-8

    fun analyze(
        ratingRuns: List<PhotoRatingRun>,
        picks: List<HeadToHeadPick> = emptyList(),
        category: String? = null,
        maxNextComparisons: Int = 3,
    ): RatingsReport {
        require(maxNextComparisons >= 0) { "maxNextComparisons must be non-negative." }

        val normalizedCategory = category?.trim()?.lowercase()?.ifBlank { null }
        val filteredRuns = if (normalizedCategory == null) {
            ratingRuns
        } else {
            ratingRuns.filter { it.category?.trim()?.lowercase() == normalizedCategory }
        }
        val filteredPicks = if (normalizedCategory == null) {
            picks
        } else {
            picks.filter { it.category?.trim()?.lowercase() == normalizedCategory }
        }

        val allIds = linkedSetOf<String>()
        filteredRuns.forEach { allIds.add(it.photoId) }
        filteredPicks.forEach {
            allIds.add(it.winnerPhotoId)
            allIds.add(it.loserPhotoId)
        }
        val sortedIds = allIds.sorted()

        val runsByPhoto = filteredRuns.groupBy { it.photoId }
        val consensusMap = sortedIds.associateWith { id ->
            computePhotoConsensus(id, runsByPhoto[id].orEmpty())
        }

        val comparisonCounts = HashMap<String, Int>(sortedIds.size)
        val pairCounts = HashMap<Pair<String, String>, Int>()
        for (pick in filteredPicks) {
            comparisonCounts[pick.winnerPhotoId] = (comparisonCounts[pick.winnerPhotoId] ?: 0) + 1
            comparisonCounts[pick.loserPhotoId] = (comparisonCounts[pick.loserPhotoId] ?: 0) + 1
            val key = canonicalPair(pick.winnerPhotoId, pick.loserPhotoId)
            pairCounts[key] = (pairCounts[key] ?: 0) + 1
        }

        // Fit Bradley–Terry only over photos that participated in at least one head-to-head pick.
        val btIds = sortedIds.filter { (comparisonCounts[it] ?: 0) > 0 }
        val btScores = if (btIds.size >= 2 && filteredPicks.isNotEmpty()) {
            fitBradleyTerryScores(btIds, filteredPicks)
        } else {
            emptyMap()
        }

        val photosWithEvidence = sortedIds.filter { id ->
            (consensusMap[id]?.overallScore != null) || (btScores[id] != null)
        }

        if (photosWithEvidence.size < 2) {
            return RatingsReport(
                status = RankingStatus.NOT_ENOUGH_DATA,
                consensusByPhoto = consensusMap,
                rankedPhotos = emptyList(),
                nextComparisons = emptyList(),
            )
        }

        val provisional = photosWithEvidence.map { id ->
            val consensus = consensusMap.getValue(id)
            val aiScore = consensus.overallScore
            val h2hScore = btScores[id]
            val compCount = comparisonCounts[id] ?: 0
            val combined = combineScores(aiScore, h2hScore, compCount)
            val confidence = computeConfidence(
                runCount = consensus.runCount,
                compCount = compCount,
                hasDisagreement = consensus.hasDisagreement,
            )
            RankedPhoto(
                rank = 0,
                photoId = id,
                combinedScore = combined,
                aiScore = aiScore,
                headToHeadScore = h2hScore,
                confidence = confidence,
                comparisonCount = compCount,
                ratingRunCount = consensus.runCount,
                hasDisagreement = consensus.hasDisagreement,
                feedback = consensus.feedback,
            )
        }.sortedWith(
            compareByDescending<RankedPhoto> { it.combinedScore }
                .thenByDescending { it.aiScore ?: 0.0 }
                .thenByDescending { it.confidence }
                .thenBy { it.photoId },
        ).mapIndexed { index, item -> item.copy(rank = index + 1) }

        val suggestions = suggestNextComparisons(provisional, pairCounts, maxNextComparisons)

        return RatingsReport(
            status = RankingStatus.RANKED,
            consensusByPhoto = consensusMap,
            rankedPhotos = provisional,
            nextComparisons = suggestions,
        )
    }

    internal fun computeCriterionConsensus(criterion: RatingCriterion, values: List<Double>): CriterionConsensus {
        require(values.isNotEmpty())
        val sorted = values.sorted()
        val trim = sorted.size >= OUTLIER_TRIM_MIN_RUNS
        val effective = if (trim) sorted.subList(1, sorted.size - 1) else sorted
        val median = medianOfSorted(effective)
        val spread = effective.last() - effective.first()
        val disagreement = sorted.size >= 2 && spread >= DISAGREEMENT_SPREAD_THRESHOLD
        return CriterionConsensus(
            criterion = criterion,
            median = median,
            spread = spread,
            runCount = sorted.size,
            trimmedOutliers = trim,
            disagreement = disagreement,
        )
    }

    private fun computePhotoConsensus(photoId: String, runs: List<PhotoRatingRun>): PhotoConsensus {
        if (runs.isEmpty()) {
            return PhotoConsensus(
                photoId = photoId,
                criteria = emptyMap(),
                overallScore = null,
                runCount = 0,
                hasDisagreement = false,
                feedback = emptyList(),
            )
        }

        val byCriterion = LinkedHashMap<RatingCriterion, MutableList<Double>>()
        for (run in runs) {
            for ((criterion, score) in run.scores) {
                byCriterion.getOrPut(criterion) { mutableListOf() }.add(score)
            }
        }

        val criteriaMap = LinkedHashMap<RatingCriterion, CriterionConsensus>()
        for (criterion in RatingCriterion.entries) {
            val values = byCriterion[criterion] ?: continue
            criteriaMap[criterion] = computeCriterionConsensus(criterion, values)
        }

        val overall = if (criteriaMap.isNotEmpty()) {
            criteriaMap.values.map { it.median }.average()
        } else null
        val anyDisagreement = criteriaMap.values.any { it.disagreement }
        val feedback = buildFeedback(criteriaMap, anyDisagreement)

        return PhotoConsensus(
            photoId = photoId,
            criteria = criteriaMap,
            overallScore = overall,
            runCount = runs.size,
            hasDisagreement = anyDisagreement,
            feedback = feedback,
        )
    }

    private fun buildFeedback(
        criteria: Map<RatingCriterion, CriterionConsensus>,
        anyDisagreement: Boolean,
    ): List<PhotoFeedbackNote> = buildList {
        for (criterion in RatingCriterion.entries) {
            val c = criteria[criterion] ?: continue
            when {
                c.median < FEEDBACK_IMPROVE_THRESHOLD -> add(improveNote(criterion))
                c.median >= FEEDBACK_STRENGTH_THRESHOLD -> add(strengthNote(criterion))
            }
        }
        if (anyDisagreement) add(PhotoFeedbackNote.RUNS_DISAGREED_CONSIDER_RERATING)
    }

    private fun improveNote(criterion: RatingCriterion): PhotoFeedbackNote = when (criterion) {
        RatingCriterion.CLEAR_FACE -> PhotoFeedbackNote.FACE_COULD_BE_CLEARER
        RatingCriterion.LIGHTING -> PhotoFeedbackNote.LIGHTING_COULD_BE_BETTER
        RatingCriterion.COMPOSITION -> PhotoFeedbackNote.COMPOSITION_COULD_BE_STRONGER
        RatingCriterion.AUTHENTICITY -> PhotoFeedbackNote.COULD_FEEL_MORE_NATURAL
        RatingCriterion.FITS_CATEGORY -> PhotoFeedbackNote.CATEGORY_FIT_IS_WEAK
    }

    private fun strengthNote(criterion: RatingCriterion): PhotoFeedbackNote = when (criterion) {
        RatingCriterion.CLEAR_FACE -> PhotoFeedbackNote.CLEAR_FACE_STRENGTH
        RatingCriterion.LIGHTING -> PhotoFeedbackNote.STRONG_LIGHTING
        RatingCriterion.COMPOSITION -> PhotoFeedbackNote.STRONG_COMPOSITION
        RatingCriterion.AUTHENTICITY -> PhotoFeedbackNote.NATURAL_AND_AUTHENTIC
        RatingCriterion.FITS_CATEGORY -> PhotoFeedbackNote.GREAT_CATEGORY_FIT
    }

    /**
     * MM iterative Bradley–Terry solver with mild Laplace regularization (`BT_PRIOR_WEIGHT`)
     * mapped onto a 1.0..10.0 scale where average strength = 5.5.
     */
    internal fun fitBradleyTerryScores(
        photoIds: List<String>,
        picks: List<HeadToHeadPick>,
    ): Map<String, Double> {
        val n = photoIds.size
        val indexById = photoIds.withIndex().associate { (i, id) -> id to i }
        val wins = DoubleArray(n)
        val pairTotal = Array(n) { DoubleArray(n) }

        for (pick in picks) {
            val w = indexById[pick.winnerPhotoId] ?: continue
            val l = indexById[pick.loserPhotoId] ?: continue
            wins[w] += 1.0
            pairTotal[w][l] += 1.0
            pairTotal[l][w] += 1.0
        }

        val strength = DoubleArray(n) { 1.0 }
        val next = DoubleArray(n)

        for (iter in 0 until BT_MAX_ITERATIONS) {
            var maxDelta = 0.0
            for (i in 0 until n) {
                var denom = BT_PRIOR_WEIGHT * (2.0 / (strength[i] + 1.0))
                for (j in 0 until n) {
                    if (i != j && pairTotal[i][j] > 0.0) {
                        denom += pairTotal[i][j] / (strength[i] + strength[j])
                    }
                }
                next[i] = if (denom > 0.0) (wins[i] + BT_PRIOR_WEIGHT) / denom else 1.0
            }

            // Normalize geometric mean of strengths to 1.0 for numerical stability.
            var logSum = 0.0
            for (i in 0 until n) logSum += ln(max(1e-12, next[i]))
            val geoMean = kotlin.math.exp(logSum / n)
            for (i in 0 until n) {
                val normalized = next[i] / geoMean
                maxDelta = max(maxDelta, abs(normalized - strength[i]))
                strength[i] = normalized
            }
            if (maxDelta < BT_TOLERANCE) break
        }

        return photoIds.indices.associate { i ->
            val probVsAvg = strength[i] / (strength[i] + 1.0)
            val scaled = (1.0 + 9.0 * probVsAvg).coerceIn(1.0, 10.0)
            photoIds[i] to scaled
        }
    }

    private fun combineScores(aiScore: Double?, h2hScore: Double?, compCount: Int): Double = when {
        aiScore != null && h2hScore != null -> {
            // Head-to-head weight scales smoothly up to 0.45 as comparisons grow.
            val h2hWeight = min(0.45, 0.15 + 0.075 * compCount)
            ((1.0 - h2hWeight) * aiScore + h2hWeight * h2hScore).coerceIn(1.0, 10.0)
        }
        aiScore != null -> aiScore
        h2hScore != null -> h2hScore
        else -> 1.0
    }

    private fun computeConfidence(runCount: Int, compCount: Int, hasDisagreement: Boolean): Double {
        val aiConf = min(1.0, runCount / 3.0) * 0.60
        val h2hConf = min(1.0, compCount / 4.0) * 0.40
        val penalty = if (hasDisagreement) 0.20 else 0.0
        return (aiConf + h2hConf - penalty).coerceIn(0.05, 1.0)
    }

    private fun suggestNextComparisons(
        ranked: List<RankedPhoto>,
        pairCounts: Map<Pair<String, String>, Int>,
        limit: Int,
    ): List<ComparisonSuggestion> {
        if (limit == 0 || ranked.size < 2) return emptyList()
        val candidates = mutableListOf<Pair<Double, ComparisonSuggestion>>()
        for (i in ranked.indices) {
            for (j in (i + 1) until ranked.size) {
                val a = ranked[i]
                val b = ranked[j]
                val pair = canonicalPair(a.photoId, b.photoId)
                val existing = pairCounts[pair] ?: 0
                val gap = abs(a.combinedScore - b.combinedScore)
                val disagreementBoost = if (a.hasDisagreement || b.hasDisagreement) -0.4 else 0.0
                val lowCompBoost = if (a.comparisonCount == 0 || b.comparisonCount == 0) -0.5 else 0.0
                // Lower priority score = more informative pair to ask next.
                val priority = existing * 3.0 + gap + disagreementBoost + lowCompBoost
                candidates.add(
                    priority to ComparisonSuggestion(
                        photoA = pair.first,
                        photoB = pair.second,
                        existingComparisons = existing,
                        scoreGap = gap,
                    ),
                )
            }
        }
        return candidates
            .sortedWith(
                compareBy<Pair<Double, ComparisonSuggestion>> { it.first }
                    .thenBy { it.second.existingComparisons }
                    .thenBy { it.second.scoreGap }
                    .thenBy { it.second.photoA }
                    .thenBy { it.second.photoB },
            )
            .take(limit)
            .map { it.second }
    }

    private fun canonicalPair(a: String, b: String): Pair<String, String> =
        if (a <= b) a to b else b to a

    private fun medianOfSorted(sorted: List<Double>): Double {
        val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) * 0.5
    }
}
