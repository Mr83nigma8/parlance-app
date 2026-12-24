package app.parlance.feature.makeover

import app.parlance.core.biocheck.BioChecker
import app.parlance.core.biocheck.BioReport
import app.parlance.core.biocheck.Severity as BioSeverity
import app.parlance.core.biocheck.TipKind as BioTipKind
import app.parlance.core.makeover.MakeoverEngine
import app.parlance.core.makeover.MakeoverReport
import app.parlance.core.makeover.PhotoGap
import app.parlance.core.makeover.PhotoLineup
import app.parlance.core.makeover.PhotoSlot
import app.parlance.core.makeover.ReportDiff
import app.parlance.core.makeover.TipKind as MakeoverTipKind
import app.parlance.core.makeover.TipSeverity
import app.parlance.core.makeover.WritingSummary
import app.parlance.core.makeover.WritingTip
import kotlin.math.roundToInt

/** Live evaluation of the owner's draft using `:core:biocheck` and `:core:makeover`. */
internal data class MakeoverEvaluation(
    val bioReport: BioReport?,
    val promptReports: Map<String, BioReport>,
    val report: MakeoverReport,
    val hasAnyInput: Boolean,
) {
    override fun toString(): String =
        "MakeoverEvaluation(hasAnyInput=$hasAnyInput, promptsChecked=${promptReports.size}, report=$report)"
}

/** Pure adapter bridging [StoredMakeoverDraft] into `:core:biocheck` and `:core:makeover`. */
internal object MakeoverEngineBridge {

    private val engine = MakeoverEngine(maxPriorities = 5)
    private const val SHORT_ENTRY_CODE_POINTS = 20

    fun codePointLength(text: String): Int = text.codePointCount(0, text.length)

    fun evaluate(
        draft: StoredMakeoverDraft,
        connectedLineup: ProfilePhotoLineup? = null,
    ): MakeoverEvaluation {
        val bioLimit = draft.bioLimit.coerceAtLeast(1)
        val promptLimit = draft.promptLimit.coerceAtLeast(1)

        val bioReport = if (draft.bioText.isNotBlank()) {
            BioChecker.check(draft.bioText, bioLimit)
        } else {
            null
        }

        val promptReports = linkedMapOf<String, BioReport>()
        for (prompt in draft.prompts) {
            if (prompt.answer.isNotBlank()) {
                promptReports[prompt.id] = BioChecker.check(prompt.answer, promptLimit)
            }
        }

        val allBioReports = buildList {
            if (bioReport != null) add(bioReport)
            addAll(promptReports.values)
        }

        val writingSummary = if (allBioReports.isEmpty()) {
            null
        } else {
            val mappedTips = allBioReports.flatMap { rep ->
                rep.tips.map { tip ->
                    WritingTip(
                        kind = mapTipKind(tip.kind),
                        severity = mapSeverity(tip.severity),
                    )
                }
            }
            val avgSpecificity = allBioReports.map { it.specificity }.average().roundToInt()
            val overLimit = allBioReports.any { rep ->
                rep.tips.any { it.kind == BioTipKind.OVER_LIMIT }
            }
            val tooShort = (bioReport != null && codePointLength(draft.bioText.trim()) < SHORT_ENTRY_CODE_POINTS) ||
                draft.prompts.any { it.answer.isNotBlank() && codePointLength(it.answer.trim()) < SHORT_ENTRY_CODE_POINTS }

            WritingSummary(
                entryCount = allBioReports.size,
                specificity = avgSpecificity,
                hasBio = bioReport != null,
                tips = mappedTips,
                tooShort = tooShort,
                overLimit = overLimit,
            )
        }

        val photoLineup = when {
            connectedLineup != null && connectedLineup.slots.isNotEmpty() -> {
                PhotoLineup(
                    slots = connectedLineup.slots.map { slot ->
                        PhotoSlot(
                            photoId = slot.slotId,
                            categories = slot.categories,
                            craftScore = slot.craftScore.coerceIn(0, 100),
                            clearSoloFace = slot.clearSoloFace,
                            inDuplicateGroup = slot.inDuplicateGroup,
                        )
                    },
                    missing = connectedLineup.missing,
                )
            }

            draft.photoSlots.isNotEmpty() -> {
                PhotoLineup(
                    slots = draft.photoSlots.map { slot ->
                        PhotoSlot(
                            photoId = slot.id,
                            categories = slot.categories.mapTo(mutableSetOf()) { it.toCore() },
                            craftScore = slot.clarity.craftScore,
                            clearSoloFace = slot.clearSoloFace,
                            inDuplicateGroup = slot.duplicateOfAnother,
                        )
                    },
                    missing = PhotoGap.entries.toSet(),
                )
            }

            else -> null
        }

        val report = engine.build(
            photos = photoLineup,
            writing = writingSummary,
        )

        val hasAnyInput = bioReport != null || promptReports.isNotEmpty() || photoLineup != null
        return MakeoverEvaluation(
            bioReport = bioReport,
            promptReports = promptReports,
            report = report,
            hasAnyInput = hasAnyInput,
        )
    }

    fun compareSnapshotToCurrent(
        earlierSnapshot: SavedMakeoverSnapshot,
        currentReport: MakeoverReport,
    ): ReportDiff? {
        val earlier = MakeoverReport.fromJson(earlierSnapshot.reportJson) ?: return null
        return earlier.compareToNewer(currentReport)
    }

    private fun mapTipKind(kind: BioTipKind): MakeoverTipKind = when (kind) {
        BioTipKind.OVER_LIMIT -> MakeoverTipKind.OVER_LIMIT
        BioTipKind.CLICHE -> MakeoverTipKind.CLICHE
        BioTipKind.NEGATIVITY -> MakeoverTipKind.NEGATIVITY
        BioTipKind.DEMAND -> MakeoverTipKind.DEMAND
        BioTipKind.GENERIC_LIST -> MakeoverTipKind.GENERIC_LIST
        BioTipKind.NO_REPLY_HOOK -> MakeoverTipKind.NO_REPLY_HOOK
        BioTipKind.CONTACT -> MakeoverTipKind.CONTACT
        BioTipKind.ALL_CAPS -> MakeoverTipKind.ALL_CAPS
        BioTipKind.EMOJI_SPAM -> MakeoverTipKind.EMOJI_SPAM
        BioTipKind.WALL_OF_TEXT -> MakeoverTipKind.WALL_OF_TEXT
    }

    private fun mapSeverity(severity: BioSeverity): TipSeverity = when (severity) {
        BioSeverity.INFO -> TipSeverity.INFO
        BioSeverity.CAUTION -> TipSeverity.CAUTION
    }
}
