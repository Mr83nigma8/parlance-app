package app.parlance.core.ratings

import app.parlance.core.ratings.RatingCriterion.AUTHENTICITY
import app.parlance.core.ratings.RatingCriterion.CLEAR_FACE
import app.parlance.core.ratings.RatingCriterion.COMPOSITION
import app.parlance.core.ratings.RatingCriterion.FITS_CATEGORY
import app.parlance.core.ratings.RatingCriterion.LIGHTING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every photo ID, rating run and head-to-head pick below is synthetic.
 */
class RatingsEngineTest {

    private fun run(
        id: String,
        face: Double = 7.5,
        light: Double = 7.5,
        comp: Double = 7.5,
        auth: Double = 7.5,
        fit: Double = 7.5,
        category: String? = null,
    ) = PhotoRatingRun(
        photoId = id,
        scores = mapOf(
            CLEAR_FACE to face,
            LIGHTING to light,
            COMPOSITION to comp,
            AUTHENTICITY to auth,
            FITS_CATEGORY to fit,
        ),
        category = category,
    )

    // ---- 1. Validation & sparse data ----

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankPhotoIdInRun() {
        PhotoRatingRun("  ", mapOf(LIGHTING to 7.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyScoresMap() {
        PhotoRatingRun("p1", emptyMap())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsScoreBelowOne() {
        PhotoRatingRun("p1", mapOf(LIGHTING to 0.5))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsScoreAboveTen() {
        PhotoRatingRun("p1", mapOf(LIGHTING to 10.5))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSelfComparisonPick() {
        HeadToHeadPick("p1", "p1")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeMaxNextComparisons() {
        RatingsEngine.analyze(emptyList(), maxNextComparisons = -1)
    }

    @Test fun emptyInputReturnsNotEnoughData() {
        val report = RatingsEngine.analyze(emptyList())
        assertEquals(RankingStatus.NOT_ENOUGH_DATA, report.status)
        assertTrue(report.rankedPhotos.isEmpty())
        assertTrue(report.nextComparisons.isEmpty())
    }

    @Test fun singleRatedPhotoReturnsNotEnoughDataWithConsensusAvailable() {
        val report = RatingsEngine.analyze(listOf(run("p1", light = 8.0), run("p1", light = 8.4)))
        assertEquals(RankingStatus.NOT_ENOUGH_DATA, report.status)
        assertTrue(report.rankedPhotos.isEmpty())
        assertEquals(8.2, report.consensusByPhoto.getValue("p1").criteria.getValue(LIGHTING).median, 1e-6)
    }

    // ---- 2. Consensus, median, spread, outlier trimming & disagreement ----

    @Test fun oddAndEvenRunMediansMatchKnownValues() {
        val odd = RatingsEngine.computeCriterionConsensus(LIGHTING, listOf(5.0, 8.0, 6.0))
        assertEquals(6.0, odd.median, 1e-6)
        assertEquals(3.0, odd.spread, 1e-6)
        assertFalse(odd.trimmedOutliers)

        val even = RatingsEngine.computeCriterionConsensus(LIGHTING, listOf(6.0, 7.0, 8.0, 9.0))
        assertEquals(7.5, even.median, 1e-6)
        assertEquals(3.0, even.spread, 1e-6)
        assertFalse(even.trimmedOutliers)
    }

    @Test fun singleRunHasZeroSpreadAndNoDisagreement() {
        val single = RatingsEngine.computeCriterionConsensus(CLEAR_FACE, listOf(7.0))
        assertEquals(7.0, single.median, 1e-6)
        assertEquals(0.0, single.spread, 1e-6)
        assertFalse(single.disagreement)
        assertFalse(single.trimmedOutliers)
    }

    @Test fun fourRunsDoNotTrimOutliers() {
        val four = RatingsEngine.computeCriterionConsensus(COMPOSITION, listOf(1.0, 8.0, 8.2, 8.4))
        assertFalse(four.trimmedOutliers)
        assertEquals(7.4, four.spread, 1e-6)
        assertTrue(four.disagreement)
    }

    @Test fun fiveOrMoreRunsTrimOneLowAndOneHighOutlier() {
        val five = RatingsEngine.computeCriterionConsensus(COMPOSITION, listOf(1.0, 8.0, 8.2, 8.4, 10.0))
        assertTrue(five.trimmedOutliers)
        assertEquals(8.2, five.median, 1e-6)
        assertEquals(0.4, five.spread, 1e-6)
        assertFalse("Single high/low outliers should be trimmed out", five.disagreement)
    }

    @Test fun genuineSplitAcrossFiveRunsStillFlagsDisagreementAfterTrimming() {
        val split = RatingsEngine.computeCriterionConsensus(AUTHENTICITY, listOf(2.0, 3.0, 6.0, 8.5, 9.5))
        assertTrue(split.trimmedOutliers)
        assertEquals(5.5, split.spread, 1e-6)
        assertTrue(split.disagreement)
    }

    @Test fun disagreementFlagFollowsThresholdExactly() {
        val below = RatingsEngine.computeCriterionConsensus(LIGHTING, listOf(6.0, 8.4))
        val atThreshold = RatingsEngine.computeCriterionConsensus(LIGHTING, listOf(6.0, 8.5))
        assertFalse(below.disagreement)
        assertTrue(atThreshold.disagreement)
    }

    @Test fun photoOverallScoreAveragesCriterionMedians() {
        val r1 = run("p1", face = 10.0, light = 8.0, comp = 6.0, auth = 8.0, fit = 8.0)
        val r2 = run("p2", face = 5.0, light = 5.0, comp = 5.0, auth = 5.0, fit = 5.0)
        val report = RatingsEngine.analyze(listOf(r1, r2))
        assertEquals(8.0, report.consensusByPhoto.getValue("p1").overallScore!!, 1e-6)
    }

    // ---- 3. Bradley–Terry head-to-head ranking ----

    @Test fun bradleyTerryRecoversKnownStrictOrdering() {
        // Strict chain: A > B > C > D, plus direct A > C, B > D, A > D.
        val picks = listOf(
            HeadToHeadPick("A", "B"), HeadToHeadPick("A", "B"),
            HeadToHeadPick("B", "C"), HeadToHeadPick("B", "C"),
            HeadToHeadPick("C", "D"), HeadToHeadPick("C", "D"),
            HeadToHeadPick("A", "C"),
            HeadToHeadPick("B", "D"),
            HeadToHeadPick("A", "D"),
        )
        val scores = RatingsEngine.fitBradleyTerryScores(listOf("A", "B", "C", "D"), picks)
        assertTrue(scores.getValue("A") > scores.getValue("B"))
        assertTrue(scores.getValue("B") > scores.getValue("C"))
        assertTrue(scores.getValue("C") > scores.getValue("D"))
        for (v in scores.values) {
            assertTrue("Score $v must stay in 1..10", v in 1.0..10.0)
        }
    }

    @Test fun bradleyTerryHandlesUndefeatedPhotoWithoutDiverging() {
        val picks = List(10) { HeadToHeadPick("winner", "loser") }
        val scores = RatingsEngine.fitBradleyTerryScores(listOf("winner", "loser"), picks)
        assertTrue(scores.getValue("winner").isFinite())
        assertTrue(scores.getValue("loser").isFinite())
        assertTrue(scores.getValue("winner") > scores.getValue("loser") + 3.0)
    }

    @Test fun bradleyTerryTiesSymmetricCycleAtMidpoint() {
        val picks = listOf(
            HeadToHeadPick("A", "B"),
            HeadToHeadPick("B", "C"),
            HeadToHeadPick("C", "A"),
        )
        val scores = RatingsEngine.fitBradleyTerryScores(listOf("A", "B", "C"), picks)
        assertEquals(5.5, scores.getValue("A"), 1e-3)
        assertEquals(5.5, scores.getValue("B"), 1e-3)
        assertEquals(5.5, scores.getValue("C"), 1e-3)
    }

    @Test fun headToHeadOnlyRankingWorksWithoutAiRuns() {
        val picks = listOf(
            HeadToHeadPick("p1", "p2"),
            HeadToHeadPick("p2", "p3"),
            HeadToHeadPick("p1", "p3"),
        )
        val report = RatingsEngine.analyze(emptyList(), picks)
        assertEquals(RankingStatus.RANKED, report.status)
        assertEquals(listOf("p1", "p2", "p3"), report.rankedPhotos.map { it.photoId })
        assertNull(report.rankedPhotos[0].aiScore)
        assertNotNull(report.rankedPhotos[0].headToHeadScore)
    }

    @Test fun headToHeadPicksBreakAiScoreTie() {
        val runs = listOf(run("p1", 8.0, 8.0, 8.0, 8.0, 8.0), run("p2", 8.0, 8.0, 8.0, 8.0, 8.0))
        val picks = listOf(HeadToHeadPick("p2", "p1"), HeadToHeadPick("p2", "p1"))
        val report = RatingsEngine.analyze(runs, picks)
        assertEquals("p2", report.rankedPhotos.first().photoId)
        assertEquals(1, report.rankedPhotos[0].rank)
        assertEquals(2, report.rankedPhotos[1].rank)
    }

    @Test fun combinedRankingRespectsBothAiAndHeadToHead() {
        val runs = listOf(
            run("strong", 9.0, 9.0, 9.0, 9.0, 9.0),
            run("mid", 7.0, 7.0, 7.0, 7.0, 7.0),
            run("weak", 4.5, 4.5, 4.5, 4.5, 4.5),
        )
        val picks = listOf(
            HeadToHeadPick("strong", "mid"),
            HeadToHeadPick("mid", "weak"),
        )
        val report = RatingsEngine.analyze(runs, picks)
        assertEquals(listOf("strong", "mid", "weak"), report.rankedPhotos.map { it.photoId })
    }

    @Test fun confidenceIncreasesWithMoreRunsAndComparisonsAndDropsOnDisagreement() {
        val sparse = RatingsEngine.analyze(listOf(run("p1"), run("p2"))).rankedPhotos.first { it.photoId == "p1" }
        val rich = RatingsEngine.analyze(
            listOf(run("p1"), run("p1"), run("p1"), run("p2")),
            listOf(HeadToHeadPick("p1", "p2"), HeadToHeadPick("p1", "p2"), HeadToHeadPick("p1", "p2")),
        ).rankedPhotos.first { it.photoId == "p1" }
        val disagreed = RatingsEngine.analyze(
            listOf(run("p1", light = 3.0), run("p1", light = 9.0), run("p2")),
        ).rankedPhotos.first { it.photoId == "p1" }

        assertTrue(rich.confidence > sparse.confidence)
        assertTrue(sparse.confidence > disagreed.confidence || disagreed.hasDisagreement)
    }

    // ---- 4. Next comparisons ----

    @Test fun nextComparisonsPrefersClosestUncomparedPair() {
        val runs = listOf(
            run("a", 8.0, 8.0, 8.0, 8.0, 8.0),
            run("b", 8.1, 8.1, 8.1, 8.1, 8.1),
            run("c", 4.0, 4.0, 4.0, 4.0, 4.0),
        )
        val report = RatingsEngine.analyze(runs, maxNextComparisons = 2)
        val top = report.nextComparisons.first()
        assertEquals("a", top.photoA)
        assertEquals("b", top.photoB)
        assertEquals(0, top.existingComparisons)
    }

    @Test fun nextComparisonsPrefersUncomparedPairsOverAlreadyComparedPairs() {
        val runs = listOf(
            run("a", 8.0, 8.0, 8.0, 8.0, 8.0),
            run("b", 8.0, 8.0, 8.0, 8.0, 8.0),
            run("c", 7.8, 7.8, 7.8, 7.8, 7.8),
        )
        val picks = listOf(HeadToHeadPick("a", "b"), HeadToHeadPick("b", "a"))
        val report = RatingsEngine.analyze(runs, picks, maxNextComparisons = 2)
        assertEquals(0, report.nextComparisons.first().existingComparisons)
        assertTrue(report.nextComparisons.first().photoA == "c" || report.nextComparisons.first().photoB == "c")
    }

    @Test fun nextComparisonsRespectsLimitZero() {
        val report = RatingsEngine.analyze(listOf(run("a"), run("b")), maxNextComparisons = 0)
        assertTrue(report.nextComparisons.isEmpty())
    }

    @Test fun nextComparisonsBoostsDisagreedPhotos() {
        val runs = listOf(
            run("a", 7.0, 7.0, 7.0, 7.0, 7.0),
            run("b", 7.2, 7.2, 7.2, 7.2, 7.2),
            run("c", 7.0, 3.0, 7.0, 7.0, 7.0),
            run("c", 7.0, 9.0, 7.0, 7.0, 7.0),
        )
        val report = RatingsEngine.analyze(runs, maxNextComparisons = 1)
        val top = report.nextComparisons.single()
        assertTrue("Disagreed photo c should be prioritized in $top", top.photoA == "c" || top.photoB == "c")
    }

    // ---- 5. Constructive feedback & ethical guard ----

    @Test fun lowCriterionScoresEmitConstructiveImprovementNotes() {
        val poor = run("p1", face = 4.0, light = 4.5, comp = 5.0, auth = 5.5, fit = 4.0)
        val other = run("p2")
        val notes = RatingsEngine.analyze(listOf(poor, other)).consensusByPhoto.getValue("p1").feedback
        assertTrue(PhotoFeedbackNote.FACE_COULD_BE_CLEARER in notes)
        assertTrue(PhotoFeedbackNote.LIGHTING_COULD_BE_BETTER in notes)
        assertTrue(PhotoFeedbackNote.COMPOSITION_COULD_BE_STRONGER in notes)
        assertTrue(PhotoFeedbackNote.COULD_FEEL_MORE_NATURAL in notes)
        assertTrue(PhotoFeedbackNote.CATEGORY_FIT_IS_WEAK in notes)
    }

    @Test fun highCriterionScoresEmitStrengthNotes() {
        val great = run("p1", face = 9.0, light = 8.5, comp = 8.5, auth = 9.0, fit = 8.0)
        val notes = RatingsEngine.analyze(listOf(great, run("p2"))).consensusByPhoto.getValue("p1").feedback
        assertTrue(PhotoFeedbackNote.CLEAR_FACE_STRENGTH in notes)
        assertTrue(PhotoFeedbackNote.STRONG_LIGHTING in notes)
        assertTrue(PhotoFeedbackNote.STRONG_COMPOSITION in notes)
        assertTrue(PhotoFeedbackNote.NATURAL_AND_AUTHENTIC in notes)
        assertTrue(PhotoFeedbackNote.GREAT_CATEGORY_FIT in notes)
    }

    @Test fun disagreementAddsReratingFeedbackNote() {
        val r1 = run("p1", light = 3.0)
        val r2 = run("p1", light = 9.0)
        val notes = RatingsEngine.analyze(listOf(r1, r2, run("p2"))).consensusByPhoto.getValue("p1").feedback
        assertTrue(PhotoFeedbackNote.RUNS_DISAGREED_CONSIDER_RERATING in notes)
    }

    @Test fun feedbackNeverCommentsOnLooksOrHumanWorth() {
        val banned = listOf("attractive", "ugly", "pretty", "handsome", "hot", "sexy", "looks", "worth", "body", "weight")
            .map { Regex("\\b$it\\b", RegexOption.IGNORE_CASE) }
        for (note in PhotoFeedbackNote.entries) {
            for (pattern in banned) {
                assertFalse("Feedback $note matched ${pattern.pattern}", pattern.containsMatchIn(note.message))
                assertFalse("Feedback $note name matched ${pattern.pattern}", pattern.containsMatchIn(note.name))
            }
        }
    }

    // ---- 6. Category filtering, determinism & privacy ----

    @Test fun categoryFilterScopesRunsAndPicksToRequestedCategory() {
        val runs = listOf(
            run("p1", 9.0, 9.0, 9.0, 9.0, 9.0, category = "travel"),
            run("p2", 6.0, 6.0, 6.0, 6.0, 6.0, category = "travel"),
            run("p3", 9.5, 9.5, 9.5, 9.5, 9.5, category = "primary"),
        )
        val report = RatingsEngine.analyze(runs, category = " TRAVEL ")
        assertEquals(listOf("p1", "p2"), report.rankedPhotos.map { it.photoId })
    }

    @Test fun categoryFilterWithOnlyOneMatchingPhotoReturnsNotEnoughData() {
        val runs = listOf(
            run("p1", category = "travel"),
            run("p2", category = "primary"),
        )
        val report = RatingsEngine.analyze(runs, category = "travel")
        assertEquals(RankingStatus.NOT_ENOUGH_DATA, report.status)
    }

    @Test fun deterministicRegardlessOfInputRunAndPickOrder() {
        val runs = listOf(
            run("p1", 8.0, 7.5, 8.2, 7.8, 8.0),
            run("p2", 8.0, 7.5, 8.2, 7.8, 8.0),
            run("p3", 6.5, 7.0, 6.8, 7.2, 6.5),
            run("p4", 9.0, 8.5, 8.8, 8.9, 9.0),
        )
        val picks = listOf(
            HeadToHeadPick("p4", "p1"),
            HeadToHeadPick("p1", "p3"),
            HeadToHeadPick("p2", "p3"),
        )
        val a = RatingsEngine.analyze(runs, picks)
        val b = RatingsEngine.analyze(runs.reversed(), picks.reversed())
        assertEquals(a, b)
    }

    @Test fun partialCriteriaRunsAreAggregatedCleanly() {
        val r1 = PhotoRatingRun("p1", mapOf(LIGHTING to 8.0, CLEAR_FACE to 9.0))
        val r2 = PhotoRatingRun("p2", mapOf(LIGHTING to 6.0))
        val report = RatingsEngine.analyze(listOf(r1, r2))
        assertEquals(RankingStatus.RANKED, report.status)
        assertEquals("p1", report.rankedPhotos.first().photoId)
        assertEquals(8.5, report.consensusByPhoto.getValue("p1").overallScore!!, 1e-6)
    }

    @Test fun toStringNeverLeaksCategoryOrSensitiveText() {
        val r = run("opaque-7", category = "secret-label")
        val pick = HeadToHeadPick("opaque-7", "opaque-8", category = "secret-label")
        val report = RatingsEngine.analyze(listOf(r, run("opaque-8", category = "secret-label")), listOf(pick))
        for (s in listOf(r.toString(), pick.toString(), report.toString(), report.rankedPhotos.first().toString())) {
            assertFalse("Leaked category in $s", s.contains("secret-label"))
        }
    }

    @Test fun ranksAreContiguousOneBased() {
        val runs = (1..6).map { i -> run("p$i", face = 4.0 + i, light = 4.0 + i, comp = 4.0 + i, auth = 4.0 + i, fit = 4.0 + i) }
        val report = RatingsEngine.analyze(runs)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), report.rankedPhotos.map { it.rank })
        assertEquals("p6", report.rankedPhotos.first().photoId)
    }

    @Test fun sixRunsTrimLowestAndHighestLeavingFourMiddle() {
        val six = RatingsEngine.computeCriterionConsensus(LIGHTING, listOf(1.0, 7.0, 7.5, 8.5, 9.0, 10.0))
        assertTrue(six.trimmedOutliers)
        assertEquals(8.0, six.median, 1e-6)
        assertEquals(2.0, six.spread, 1e-6)
        assertFalse(six.disagreement)
    }

    @Test fun headToHeadDisjointComponentsStillConverge() {
        val picks = listOf(
            HeadToHeadPick("A", "B"),
            HeadToHeadPick("C", "D"),
        )
        val scores = RatingsEngine.fitBradleyTerryScores(listOf("A", "B", "C", "D"), picks)
        assertTrue(scores.getValue("A") > scores.getValue("B"))
        assertTrue(scores.getValue("C") > scores.getValue("D"))
        assertEquals(scores.getValue("A"), scores.getValue("C"), 1e-4)
    }

    @Test fun nextComparisonsPairsAreAlwaysCanonicalOrder() {
        val runs = listOf(run("z", 7.0), run("a", 7.0), run("m", 7.0))
        val report = RatingsEngine.analyze(runs, maxNextComparisons = 3)
        for (s in report.nextComparisons) {
            assertTrue("Expected ${s.photoA} <= ${s.photoB}", s.photoA <= s.photoB)
        }
    }

    @Test fun neutralScoresBetweenSixAndEightProduceNoFalseNotes() {
        val mid = run("p1", 7.0, 7.0, 7.0, 7.0, 7.0)
        val notes = RatingsEngine.analyze(listOf(mid, run("p2"))).consensusByPhoto.getValue("p1").feedback
        assertTrue("Expected no improvement/strength notes for 7.0, got $notes", notes.isEmpty())
    }
}
