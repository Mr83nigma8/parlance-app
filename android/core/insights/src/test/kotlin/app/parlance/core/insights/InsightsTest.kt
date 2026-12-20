package app.parlance.core.insights

import app.parlance.core.insights.Metric.*
import app.parlance.core.insights.Provenance.*
import app.parlance.core.insights.Verdict.*
import java.time.Instant
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. All version labels, IDs, counts, platforms, and times are synthetic. */
class InsightsTest {
    private val start = Instant.parse("2026-01-01T00:00:00Z")
    private val version = AssetVersion("v1", AssetKind.BIO, start, "TEST DATA", "hash-a")
    private val comparison = Comparisons()
    private val window = Period(start, day(60))
    private fun day(days: Int) = start.plusSeconds(days * 86400L)
    private fun live(a: Int, b: Int, platform: String = "site") =
        LivePeriod("v1", platform, Period(day(a), day(b)), ACTUAL)
    private fun count(n: Long, at: Int, metric: Metric = MATCHES, source: Provenance = ACTUAL) =
        Observation("v1", "site", day(at), metric, n, source)
    private fun report(periods: List<LivePeriod>, vararg results: Observation) =
        Results.report(version, "site", window, periods, results.toList())
    private fun sample(n: Long, from: Int = 0, days: Int = 10) =
        report(listOf(live(from,from+days)), count(n,from), count(n,from, REPLIES), count(100,from,MESSAGES_SENT))
    private fun p(n: Long, trials: Long = 100) = Proportion(n, trials, setOf(ACTUAL))
    private fun daily(a: VersionReport, b: VersionReport) = comparison.perDay(a, b, MATCHES)
    private fun message(hours: Long?, id: String = "TEST DATA", style: String = "s", source: Provenance = ACTUAL) =
        MessageUse(id, style, start, hours?.let { start.plusSeconds(it * 3600) }, source)
    private fun style(vararg uses: MessageUse, horizon: Horizon = Horizon.HOURS_24, now: Instant = day(4)) =
        MessageResults.byStyle(uses.toList(), horizon, now).single()

    @Test fun knownWilsonLower() = assertEquals(0.236593, p(5,10).wilson().lower, 0.000001)
    @Test fun knownWilsonUpper() = assertEquals(0.763407, p(5,10).wilson().upper, 0.000001)
    @Test fun zeroSuccessBound() = assertEquals(0.277533, p(0,10).wilson().upper, 0.000001)
    @Test fun perfectBound() = assertEquals(0.722467, p(10,10).wilson().lower, 0.000001)
    @Test fun boundsAtZero() = assertEquals(0.0, p(0).wilson().lower, 0.0)
    @Test fun boundsAtOne() = assertEquals(1.0, p(100).wilson().upper, 0.0)
    @Test fun invalidRate() { assertThrows(IllegalArgumentException::class.java) { p(6,5) } }
    @Test fun zeroDenominator() { assertThrows(IllegalArgumentException::class.java) { p(0,0) } }
    @Test fun negativeCount() { assertThrows(IllegalArgumentException::class.java) { count(-1,0) } }
    @Test fun zeroPeriod() { assertThrows(IllegalArgumentException::class.java) { live(0,0) } }
    @Test fun smallSampleWinsNothing() = assertEquals(NOT_ENOUGH_DATA, comparison.proportions(p(0,29),p(100)).verdict)
    @Test fun minimumIsInclusive() = assertEquals(BETTER, comparison.proportions(p(0,30),p(30,30)).verdict)
    @Test fun trialShortfall() = assertEquals(23L, comparison.proportions(p(2,7),p(100)).additionalTrials)
    @Test fun candidateWorse() = assertEquals(WORSE, comparison.proportions(p(95),p(5)).verdict)
    @Test fun overlappingIntervals() = assertEquals(NO_CLEAR_DIFFERENCE, comparison.proportions(p(40),p(49)).verdict)
    @Test fun tinyEffectEvenWithHugeSample() = assertEquals(Reason.SMALL_EFFECT,
        comparison.proportions(p(50000,100000),p(51000,100000)).reason)
    @Test fun differentPlatformsDoNotMix() = assertEquals(5.0, report(listOf(live(0,5),live(0,9,"other"))).liveDays,0.0)
    @Test fun unionOverlapping() = assertEquals(12.0, report(listOf(live(3,12),live(0,7),live(4,5))).liveDays,0.0)
    @Test fun separateGaps() = assertEquals(4.0, report(listOf(live(0,2),live(3,5))).liveDays,0.0)
    @Test fun limitToQuery() = assertEquals(60.0, report(listOf(live(-2,100))).liveDays,0.0)
    @Test fun skipOutsidePeriod() = assertNull(report(listOf(live(0,2)),count(1,2)).perDay(MATCHES))
    @Test fun excludeOtherAssets() {
        val other = Observation("v2", "site", day(2), LIKES, 42, ACTUAL)
        assertTrue(report(listOf(live(0,4)), other).totals.isEmpty())
    }
    @Test fun overlapNoDoubleCount() = assertEquals(1L, report(listOf(live(0,5),live(1,3)), count(1,2)).totals.getValue(MATCHES).count)
    @Test fun springDayIs23Hours() {
        val a = ZonedDateTime.parse("2026-03-08T00:00-06:00[America/Chicago]")
        val period = Period(a.toInstant(),a.plusDays(1).toInstant())
        val r = Results.report(version,"site",period,listOf(LivePeriod("v1","site",period,USER_REPORTED)),emptyList())
        assertEquals(23.0/24, r.liveDays, 0.000001)
        assertEquals(setOf(USER_REPORTED), r.exposure.inputs)
    }
    @Test fun dailyMetrics() {
        for (metric in listOf(MATCHES, LIKES, CONVERSATIONS_STARTED, DATES)) {
            val result = report(listOf(live(0,10)),count(28,2,metric))
            assertEquals(2.8, result.perDay(metric)!!.value,0.00001)
        }
    }
    @Test fun noObservationsAreUnknown() = assertNull(report(listOf(live(0,1))).perDay(LIKES))
    @Test fun explicitZeroIsMeasured() = assertEquals(0.0,sample(0).perDay(MATCHES)!!.value,0.0)
    @Test fun missingReplyData() = assertNull(report(listOf(live(0,1)),count(5,0,MESSAGES_SENT)).replyRate())
    @Test fun replyRate() = assertEquals(0.3,sample(30).replyRate()!!.rate.value,0.001)
    @Test fun tooManyReplies() = assertNull(sample(101).replyRate())
    @Test fun mixedSourcesStayVisible() {
        val result = report(listOf(live(0,1)),count(1,0),count(3,0,source=USER_REPORTED),count(5,0,source=ESTIMATED))
        val total = result.totals.getValue(MATCHES)
        assertTrue(total.mixed)
        assertEquals(9L, total.count)
        assertEquals(Provenance.entries.toSet(),total.sources)
        assertEquals(total.sources,result.perDay(MATCHES)!!.inputs)
    }
    @Test fun calculatedIsEstimated() = assertEquals(ESTIMATED,p(20).rate.source)
    @Test fun sourcesOnInconclusive() = assertEquals(setOf(ACTUAL),comparison.proportions(null,p(1)).inputs)
    @Test fun shortExposure() = assertEquals(5, daily(sample(10,0,2),sample(50,10)).additionalDays)
    @Test fun tooFewEvents() = assertEquals(NOT_ENOUGH_DATA,daily(sample(1),sample(18,10)).verdict)
    @Test fun overlapBlocksClaims() = assertEquals(Reason.OVERLAPPING_PERIODS,daily(sample(0),sample(90,9)).reason)
    @Test fun ratesOverOnePerDay() = assertEquals(BETTER,daily(sample(20),sample(100,10)).verdict)
    @Test fun unequalDurationSameRate() = assertEquals(NO_CLEAR_DIFFERENCE,daily(sample(30),sample(90,10,30)).verdict)
    @Test fun preferBaseline() = assertEquals(Advice.KEEP_BASELINE,daily(sample(100),sample(10,10)).advice)
    @Test fun preferCandidate() = assertEquals(Advice.KEEP_CANDIDATE,comparison.replies(sample(10),sample(90,10)).advice)
    @Test fun noFabricatedCount() = assertEquals(Reason.MISSING_MEASUREMENTS,daily(sample(10), report(listOf(live(20,40)))).reason)
    @Test fun replyAt24() = assertEquals(ReplyOutcome.WITHIN_24H,message(24).outcome(day(1)))
    @Test fun replyAt72() = assertEquals(ReplyOutcome.WITHIN_72H,message(72).outcome(day(3)))
    @Test fun replyAfter72() = assertEquals(ReplyOutcome.NO_REPLY_WITHIN_72H,message(73).outcome(day(4)))
    @Test fun pendingIsNotAFailure() = assertEquals(ReplyOutcome.PENDING,message(null).outcome(day(2)))
    @Test fun futureReplyIgnored() = assertEquals(ReplyOutcome.PENDING,message(36).outcome(day(1)))
    @Test fun noReply() = assertEquals(ReplyOutcome.NO_REPLY_WITHIN_72H,message(null).outcome(day(4)))
    @Test fun immatureRepliesExcluded() = assertNull(style(message(2),now=start.plusSeconds(8000)).rate)
    @Test fun styleRate24() = assertEquals(0.5,style(message(3),message(30,"use2")).rate!!.rate.value,0.0)
    @Test fun styleRate72() = assertEquals(1.0,style(message(3),message(30,"use2"),horizon=Horizon.HOURS_72).rate!!.rate.value,0.0)
    @Test fun styleMixedSources() = assertEquals(setOf(ACTUAL,USER_REPORTED),style(message(1),message(null,"use2",source=USER_REPORTED)).rate!!.inputs)
    @Test fun doNotPoolStyles() = assertEquals(2,MessageResults.byStyle(listOf(message(2),message(1,"id2","s2")),Horizon.HOURS_24,day(2)).size)
    @Test fun stylesUseSameSampleRules() = assertEquals(NOT_ENOUGH_DATA,comparison.styles(style(message(null)),style(message(1))).verdict)
    @Test fun differentHorizonsCannotCompare() = assertEquals(Reason.DIFFERENT_CONTEXTS,comparison.styles(style(message(1)),style(message(3),horizon=Horizon.HOURS_72)).reason)
    @Test fun duplicateUseRejected() { assertThrows(IllegalArgumentException::class.java) { style(message(2),message(2)) } }
    @Test fun personalFieldsHidden() = assertFalse(listOf(version,message(1),style(message(3))).toString().contains("TEST DATA"))
}
