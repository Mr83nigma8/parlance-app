package app.parlance.core.makeover

import kotlin.math.roundToInt

/**
 * A coaching rubric, never a prediction of replies. Scores require at least two distinct photos
 * and, for writing, one or more entries with a measured specificity score. Overall needs both.
 * Missing sections generate neither a score nor advice. An explicitly empty section can still
 * support a concrete first step. The display cap never affects scores or comparisons.
 */
class MakeoverEngine(private val maxPriorities: Int = 3) {
    init { require(maxPriorities in 1..5) }

    fun build(
        photos: PhotoLineup? = null,
        writing: WritingSummary? = null,
        comparison: VersionComparison? = null,
    ): MakeoverReport {
        val findings = mutableListOf<Priority>()
        val photoScore = assessPhotos(photos, findings)
        val writingScore = assessWriting(writing, findings)
        val ordered = findings.sortedWith(
            compareBy<Priority> { it.action.tier }
                .thenBy { it.action }
                .thenBy { it.slotIndex }
                .thenBy { it.gap },
        )
        val change = comparison?.let {
            RateChange(it.metric, if (it.hasEnoughEvidence) (it.after - it.before) * 100 else null)
        }
        return MakeoverReport(
            MakeoverReport.VERSION, photoScore, writingScore, combined(photoScore, writingScore),
            change, photos != null, writing != null, ordered, maxPriorities,
        )
    }

    private fun assessPhotos(lineup: PhotoLineup?, out: MutableList<Priority>): Readiness {
        if (lineup == null) return Readiness(null)
        val slots = lineup.slots
        val missingLead = slots.firstOrNull()?.clearSoloFace != true
        if (missingLead) out.add(Priority(Action.CHOOSE_SOLO_LEAD))
        val seen = mutableSetOf<String>()
        val duplicates = mutableSetOf<String>()
        val lowQuality = mutableSetOf<String>()
        for ((index, slot) in slots.withIndex()) {
            val repeated = !seen.add(slot.photoId)
            if ((repeated || slot.inDuplicateGroup) && duplicates.add(slot.photoId)) {
                out.add(Priority(Action.REPLACE_DUPLICATE, slot.photoId, index))
            }
            if (slot.craftScore < 35 && lowQuality.add(slot.photoId)) {
                out.add(Priority(Action.IMPROVE_CLARITY, slot.photoId, index))
            }
        }
        val present = slots.flatMapTo(mutableSetOf()) { it.categories }
        val gaps = lineup.missing.filterNot { it.coveredBy(present) }
        for (gap in gaps) out.add(Priority(Action.ADD_VARIETY, gap = gap))
        if (seen.size < 2) return Readiness(null)
        // The craft mean already accounts for low technical quality. Avoid a second deduction.
        val mean = slots.map { it.craftScore }.average().roundToInt()
        val penalty = (if (missingLead) 15 else 0) + minOf(3, duplicates.size) * 10 + gaps.size * 5
        return Readiness((mean - penalty).coerceAtLeast(0))
    }

    private fun PhotoGap.coveredBy(categories: Set<PhotoCategory>) = when (this) {
        PhotoGap.WIDER_FRAMING -> PhotoCategory.FULL_BODY in categories
        PhotoGap.EVERYDAY_OR_CANDID -> PhotoCategory.EVERYDAY in categories
        PhotoGap.SOCIAL -> PhotoCategory.SOCIAL in categories
        PhotoGap.LIFESTYLE_VARIETY -> categories.any {
            it == PhotoCategory.HOBBIES || it == PhotoCategory.TRAVEL || it == PhotoCategory.OUTDOORS
        }
    }

    private fun assessWriting(summary: WritingSummary?, out: MutableList<Priority>): Readiness {
        if (summary == null) return Readiness(null)
        if (!summary.hasBio) out.add(Priority(Action.ADD_BIO))
        if (summary.entryCount == 0) return Readiness(null)

        // One action per concern. Multiple spans or equivalent flags use the strongest severity.
        val penalties = mutableMapOf<Action, Int>()
        fun record(action: Action, severity: TipSeverity) {
            val points = if (severity == TipSeverity.CAUTION) 10 else 5
            penalties[action] = maxOf(points, penalties[action] ?: 0)
        }
        for (tip in summary.tips) record(tip.kind.action, tip.severity)
        if (summary.overLimit) record(Action.TRIM_TO_LIMIT, TipSeverity.CAUTION)
        if (summary.tooShort || (summary.specificity != null && summary.specificity < 50)) {
            record(Action.ADD_DETAIL, TipSeverity.INFO)
        }
        for (action in penalties.keys) out.add(Priority(action))
        val specificity = summary.specificity ?: return Readiness(null)
        val score = specificity - penalties.values.sum() - if (summary.hasBio) 0 else 15
        return Readiness(score.coerceAtLeast(0))
    }
}
