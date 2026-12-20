package app.parlance.core.insights

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

data class Interval(val lower: Double, val upper: Double, val inputs: Set<Provenance>) {
    val source = Provenance.ESTIMATED
}

data class Proportion(val successes: Long, val trials: Long, val inputs: Set<Provenance>) {
    init { require(trials > 0 && successes in 0..trials && inputs.isNotEmpty()) }
    val rate = Estimate(successes.toDouble() / trials, inputs)

    /** Two-sided 95% Wilson score interval for a binomial proportion. */
    fun wilson(): Interval {
        val z = 1.959963984540054
        val n = trials.toDouble()
        val p = rate.value
        val center = p + z * z / (2 * n)
        val half = z * sqrt((p * (1 - p) + z * z / (4 * n)) / n)
        val divisor = 1 + z * z / n
        return Interval(
            if (successes == 0L) 0.0 else (center - half) / divisor,
            if (successes == trials) 1.0 else (center + half) / divisor,
            inputs,
        )
    }
}

enum class Verdict { BETTER, WORSE, NO_CLEAR_DIFFERENCE, NOT_ENOUGH_DATA }
enum class Reason {
    MISSING_MEASUREMENTS, DIFFERENT_CONTEXTS, OVERLAPPING_PERIODS, SHORT_EXPOSURE,
    SMALL_SAMPLE, SMALL_EFFECT, UNCERTAIN, HIGHER_RATE, LOWER_RATE,
}
enum class Advice { KEEP_CANDIDATE, KEEP_BASELINE, KEEP_MEASURING, CHECK_INPUTS }

@ConsistentCopyVisibility
data class Comparison internal constructor(
    val verdict: Verdict,
    val reason: Reason,
    val advice: Advice,
    val inputs: Set<Provenance>,
    val baseline: Estimate? = null,
    val candidate: Estimate? = null,
    val additionalDays: Int? = null,
    val additionalTrials: Long? = null,
) {
    val source = Provenance.ESTIMATED
}

/**
 * Compare the candidate to the baseline. Only sufficiently large effects with adequate samples
 * and separated evidence get directional verdicts. This measures associations, not causation.
 */
class Comparisons(
    private val minTrials: Long = 30,
    private val minDays: Int = 7,
    private val minEvents: Long = 20,
    private val minRateDifference: Double = 0.05,
) {
    init {
        require(minTrials > 0 && minDays > 0 && minEvents > 0)
        require(minRateDifference.isFinite() && minRateDifference >= 0)
    }

    fun styles(a: StyleReport, b: StyleReport): Comparison {
        val sources = a.rate?.inputs.orEmpty() + b.rate?.inputs.orEmpty()
        if (a.horizon != b.horizon) return unavailable(Reason.DIFFERENT_CONTEXTS, sources)
        return proportions(a.rate, b.rate)
    }

    fun proportions(a: Proportion?, b: Proportion?): Comparison {
        val sources = a?.inputs.orEmpty() + b?.inputs.orEmpty()
        if (a == null || b == null) return unavailable(Reason.MISSING_MEASUREMENTS, sources)
        val shortfall = minTrials - minOf(a.trials, b.trials)
        if (shortfall > 0) return Comparison(
            Verdict.NOT_ENOUGH_DATA, Reason.SMALL_SAMPLE, Advice.KEEP_MEASURING,
            sources, a.rate, b.rate, additionalTrials = shortfall,
        )
        val first = a.wilson()
        val second = b.wilson()
        return decide(a.rate, b.rate, first.upper < second.lower || second.upper < first.lower)
    }

    fun replies(a: VersionReport, b: VersionReport): Comparison {
        val inputs = listOf(a, b).flatMap {
            it.totals[Metric.REPLIES]?.sources.orEmpty() + it.totals[Metric.MESSAGES_SENT]?.sources.orEmpty()
        }.toSet() + a.exposureInputs + b.exposureInputs
        precheck(a, b, inputs)?.let { return it }
        val first = a.replyRate() ?: return unavailable(Reason.MISSING_MEASUREMENTS, inputs)
        val second = b.replyRate() ?: return unavailable(Reason.MISSING_MEASUREMENTS, inputs)
        return proportions(first, second).copy(inputs = inputs)
    }

    /** Counts per day can exceed one. Condition on the total count and use a Wilson interval
     * for B's share of events. Under equal Poisson rates the share is B's fraction of exposure. */
    fun perDay(a: VersionReport, b: VersionReport, metric: Metric): Comparison {
        val first = a.totals[metric]
        val second = b.totals[metric]
        val sources = first?.sources.orEmpty() + second?.sources.orEmpty() + a.exposureInputs + b.exposureInputs
        precheck(a, b, sources)?.let { return it }
        if (first == null || second == null) return unavailable(Reason.MISSING_MEASUREMENTS, sources)
        val count = Math.addExact(first.count, second.count)
        if (count < minEvents) return Comparison(
            Verdict.NOT_ENOUGH_DATA, Reason.SMALL_SAMPLE, Advice.KEEP_MEASURING,
            sources, a.perDay(metric), b.perDay(metric),
        )
        val interval = Proportion(second.count, count, sources).wilson()
        val expected = b.liveDays / (a.liveDays + b.liveDays)
        return decide(a.perDay(metric)!!, b.perDay(metric)!!, expected < interval.lower || expected > interval.upper)
    }

    private fun precheck(a: VersionReport, b: VersionReport, sources: Set<Provenance>): Comparison? {
        if (a.platform != b.platform || a.version.kind != b.version.kind) {
            return unavailable(Reason.DIFFERENT_CONTEXTS, sources)
        }
        if (a.live.any { first -> b.live.any { first.overlaps(it) } }) {
            return unavailable(Reason.OVERLAPPING_PERIODS, sources)
        }
        val missing = minDays - minOf(a.liveDays, b.liveDays)
        if (missing > 0) return Comparison(
            Verdict.NOT_ENOUGH_DATA, Reason.SHORT_EXPOSURE, Advice.KEEP_MEASURING,
            sources, additionalDays = ceil(missing).toInt(),
        )
        return null
    }

    private fun unavailable(reason: Reason, inputs: Set<Provenance>) =
        Comparison(Verdict.NOT_ENOUGH_DATA, reason, Advice.CHECK_INPUTS, inputs)

    private fun decide(a: Estimate, b: Estimate, separated: Boolean): Comparison {
        fun result(verdict: Verdict, reason: Reason, advice: Advice) =
            Comparison(verdict, reason, advice, a.inputs + b.inputs, a, b)

        return when {
            abs(a.value - b.value) < minRateDifference ->
                result(Verdict.NO_CLEAR_DIFFERENCE, Reason.SMALL_EFFECT, Advice.KEEP_MEASURING)
            !separated -> result(Verdict.NO_CLEAR_DIFFERENCE, Reason.UNCERTAIN, Advice.KEEP_MEASURING)
            b.value > a.value -> result(Verdict.BETTER, Reason.HIGHER_RATE, Advice.KEEP_CANDIDATE)
            else -> result(Verdict.WORSE, Reason.LOWER_RATE, Advice.KEEP_BASELINE)
        }
    }
}
