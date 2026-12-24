package app.parlance.core.makeover

/** Inputs are summaries. Keep actual photos and writing outside the report engine. */
enum class PhotoCategory {
    PRIMARY, EVERYDAY, FULL_BODY, HOBBIES, TRAVEL, SPORTS_FITNESS, PETS, OUTDOORS,
    PROFESSIONAL_FORMAL, SOCIAL, VIBE, CUSTOM,
}

data class PhotoSlot(
    val photoId: String,
    val categories: Set<PhotoCategory>,
    val craftScore: Int,
    val clearSoloFace: Boolean,
    val inDuplicateGroup: Boolean = false,
) {
    init {
        require(photoId.isNotBlank())
        require(craftScore in 0..100)
    }

    override fun toString() = "PhotoSlot(categories=${categories.size}, craftScore=$craftScore)"
}

data class PhotoLineup(
    val slots: List<PhotoSlot>,
    val missing: Set<PhotoGap> = emptySet(),
) {
    override fun toString() = "PhotoLineup(slots=${slots.size}, missing=${missing.size})"
}

enum class TipSeverity { INFO, CAUTION }

enum class TipKind(internal val action: Action) {
    OVER_LIMIT(Action.TRIM_TO_LIMIT),
    CLICHE(Action.REPLACE_CLICHE),
    VAGUE(Action.ADD_DETAIL),
    GENERIC_LIST(Action.ADD_DETAIL),
    NO_REPLY_HOOK(Action.ADD_OPENING),
    NEGATIVITY(Action.DESCRIBE_INTEREST),
    DEMAND(Action.REPHRASE_PREFERENCE),
    CONTACT(Action.REMOVE_CONTACT_DETAILS),
    ALL_CAPS(Action.MIX_CASE),
    EMOJI_SPAM(Action.SIMPLIFY_EMOJI),
    WALL_OF_TEXT(Action.BREAK_UP_TEXT),
}

data class WritingTip(val kind: TipKind, val severity: TipSeverity = TipSeverity.INFO)

data class WritingSummary(
    val entryCount: Int,
    val specificity: Int?,
    val hasBio: Boolean = entryCount > 0,
    val tips: List<WritingTip> = emptyList(),
    val tooShort: Boolean = false,
    val overLimit: Boolean = false,
) {
    init {
        require(entryCount >= 0)
        require(entryCount > 0 || !hasBio)
        require(specificity == null || specificity in 0..100)
    }

    override fun toString() = "WritingSummary(entries=$entryCount, specificity=$specificity, tips=${tips.size})"
}

/** Rates are fractions of comparable trials (0 through 1). The evidence decision belongs upstream. */
data class VersionComparison(
    val metric: Metric,
    val before: Double,
    val after: Double,
    val hasEnoughEvidence: Boolean,
) {
    init { require(before in 0.0..1.0 && after in 0.0..1.0) }

    override fun toString() = "VersionComparison(metric=$metric)"
}
