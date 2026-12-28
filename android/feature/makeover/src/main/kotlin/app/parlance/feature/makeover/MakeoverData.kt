package app.parlance.feature.makeover

import app.parlance.core.makeover.PhotoCategory
import kotlinx.serialization.Serializable

/** Preset dating apps with approximate starting character limits (apps change them over time). */
@Serializable
internal enum class MakeoverAppPreset(
    val defaultName: String,
    val approxBioLimit: Int,
    val approxPromptLimit: Int,
) {
    // The two he uses most come first (owner, 2026-12-28). Neither publishes its limits, so these are a safe start.
    SDC("SDC", approxBioLimit = 1000, approxPromptLimit = 250),
    BLK("BLK", approxBioLimit = 500, approxPromptLimit = 150),
    HINGE("Hinge", approxBioLimit = 300, approxPromptLimit = 150),
    TINDER("Tinder", approxBioLimit = 500, approxPromptLimit = 140),
    BUMBLE("Bumble", approxBioLimit = 300, approxPromptLimit = 160),
    OTHER("Other", approxBioLimit = 300, approxPromptLimit = 150),
}

/** Serializable mirror of [PhotoCategory] for encrypted on-device storage. */
@Serializable
internal enum class StoredPhotoCategory {
    PRIMARY,
    EVERYDAY,
    FULL_BODY,
    HOBBIES,
    TRAVEL,
    SPORTS_FITNESS,
    PETS,
    OUTDOORS,
    PROFESSIONAL_FORMAL,
    SOCIAL,
    VIBE,
    CUSTOM,
    ;

    fun toCore(): PhotoCategory = when (this) {
        PRIMARY -> PhotoCategory.PRIMARY
        EVERYDAY -> PhotoCategory.EVERYDAY
        FULL_BODY -> PhotoCategory.FULL_BODY
        HOBBIES -> PhotoCategory.HOBBIES
        TRAVEL -> PhotoCategory.TRAVEL
        SPORTS_FITNESS -> PhotoCategory.SPORTS_FITNESS
        PETS -> PhotoCategory.PETS
        OUTDOORS -> PhotoCategory.OUTDOORS
        PROFESSIONAL_FORMAL -> PhotoCategory.PROFESSIONAL_FORMAL
        SOCIAL -> PhotoCategory.SOCIAL
        VIBE -> PhotoCategory.VIBE
        CUSTOM -> PhotoCategory.CUSTOM
    }
}

/** Simple self-reported photo clarity tier mapped to `:core:makeover`'s craft score. */
@Serializable
internal enum class PhotoClarityLevel(val craftScore: Int) {
    CLEAR(80),
    OKAY(65),
    BLURRY_OR_DIM(30),
}

/** One prompt question + answer pair in the owner's profile draft. */
@Serializable
internal data class StoredPromptEntry(
    val id: String,
    val question: String = "",
    val answer: String = "",
) {
    override fun toString(): String = "StoredPromptEntry(hasAnswer=${answer.isNotBlank()})"
}

/** One self-described photo slot in the optional lineup summary (never reads `:feature:photos`). */
@Serializable
internal data class StoredPhotoSlot(
    val id: String,
    val clearSoloFace: Boolean = false,
    val categories: Set<StoredPhotoCategory> = emptySet(),
    val clarity: PhotoClarityLevel = PhotoClarityLevel.CLEAR,
    val duplicateOfAnother: Boolean = false,
) {
    override fun toString(): String =
        "StoredPhotoSlot(categories=${categories.size}, solo=$clearSoloFace, clarity=$clarity)"
}

/** Current editable profile draft (encrypted when saved). */
@Serializable
internal data class StoredMakeoverDraft(
    val appPreset: MakeoverAppPreset = MakeoverAppPreset.HINGE,
    val customAppName: String = "",
    val bioLimit: Int = MakeoverAppPreset.HINGE.approxBioLimit,
    val promptLimit: Int = MakeoverAppPreset.HINGE.approxPromptLimit,
    val bioText: String = "",
    val prompts: List<StoredPromptEntry> = emptyList(),
    val photoSlots: List<StoredPhotoSlot> = emptyList(),
) {
    val effectiveAppName: String
        get() = if (appPreset == MakeoverAppPreset.OTHER) {
            customAppName.trim().ifEmpty { appPreset.defaultName }
        } else {
            appPreset.defaultName
        }

    override fun toString(): String =
        "StoredMakeoverDraft(app=$appPreset, prompts=${prompts.size}, photos=${photoSlots.size})"
}

/**
 * A profile he hasn't started on is for SDC, where he meets most people (owner, 2026-12-28). The defaults
 * above stay as they are: a saved draft leaves out whatever equals them.
 */
internal fun StoredMakeoverDraft.orForSdc(): StoredMakeoverDraft = if (this != StoredMakeoverDraft()) this else copy(
    appPreset = MakeoverAppPreset.SDC,
    bioLimit = MakeoverAppPreset.SDC.approxBioLimit,
    promptLimit = MakeoverAppPreset.SDC.approxPromptLimit,
)

/** A saved Makeover report snapshot, holding [MakeoverReport.toJson] for later comparison. */
@Serializable
internal data class SavedMakeoverSnapshot(
    val id: String,
    val label: String,
    val savedDate: String,
    val appName: String,
    val reportJson: String,
) {
    override fun toString(): String = "SavedMakeoverSnapshot(savedDate=$savedDate)"
}

/** Root encrypted document persisted by [MakeoverStore]. */
@Serializable
internal data class StoredMakeoverState(
    val draft: StoredMakeoverDraft = StoredMakeoverDraft(),
    val snapshots: List<SavedMakeoverSnapshot> = emptyList(),
) {
    override fun toString(): String =
        "StoredMakeoverState(snapshots=${snapshots.size}, photos=${draft.photoSlots.size})"
}
