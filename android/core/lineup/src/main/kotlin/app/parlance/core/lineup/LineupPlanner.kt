package app.parlance.core.lineup

import java.time.Duration
import java.time.Instant

/**
 * Deterministic photo-lineup planner for X Discover (§15) and X Makeover (§19).
 *
 * Ranks photos strictly by technical photo quality, clarity, composition categories, recency,
 * favorites and duplicate deduplication — never judging a person's looks.
 */
object LineupPlanner {
    private const val DEFAULT_QUALITY_FALLBACK = 65.0
    private val RECENT_WINDOW: Duration = Duration.ofDays(180)
    private val MEDIUM_RECENT_WINDOW: Duration = Duration.ofDays(540)

    fun plan(
        photos: List<LineupPhoto>,
        slotCount: Int = 6,
        pinnedSlots: Map<Int, String> = emptyMap(),
        now: Instant? = null,
        config: LineupConfig = LineupConfig(),
    ): LineupPlan {
        require(slotCount >= 1) { "slotCount must be at least 1." }

        val byId = LinkedHashMap<String, LineupPhoto>(photos.size)
        for (photo in photos) {
            require(byId.put(photo.id, photo) == null) { "Duplicate photo id: ${photo.id}" }
        }

        val pinnedIds = HashSet<String>(pinnedSlots.size)
        for ((slotIdx, photoId) in pinnedSlots) {
            require(slotIdx in 0 until slotCount) { "Pinned slot $slotIdx is out of 0..${slotCount - 1}." }
            require(photoId in byId) { "Pinned photo id '$photoId' is not in the library." }
            require(pinnedIds.add(photoId)) { "Photo '$photoId' cannot be pinned to multiple slots." }
        }

        // Canonical deterministic order independent of input list order.
        val canonicalPhotos = photos.sortedBy { it.id }
        val referenceTime = now ?: canonicalPhotos.mapNotNull { it.takenAt }.maxOrNull()
        val baseScores = canonicalPhotos.associate { it.id to computeBaseScore(it, referenceTime, config) }

        val placed = arrayOfNulls<LineupSlot>(slotCount)
        val usedIds = HashSet<String>()
        val usedGroups = HashSet<String>()
        val usedCategories = HashSet<PhotoCategory>()
        var groupPhotosPlaced = 0

        fun place(slotIdx: Int, photo: LineupPhoto, reason: SlotReason) {
            placed[slotIdx] = LineupSlot(slotIdx, photo.id, reason)
            usedIds.add(photo.id)
            photo.duplicateGroup?.let { usedGroups.add(it) }
            usedCategories.addAll(photo.categories)
            if (photo.isGroupPhoto) groupPhotosPlaced++
        }

        // 1. Honor owner-pinned slots exactly where they are.
        for ((slotIdx, photoId) in pinnedSlots.toSortedMap()) {
            place(slotIdx, byId.getValue(photoId), SlotReason.PINNED_BY_OWNER)
        }

        fun isQualityEligible(photo: LineupPhoto): Boolean =
            (photo.qualityScore ?: DEFAULT_QUALITY_FALLBACK.toInt()) >= config.minQualityScore

        fun isAvailable(photo: LineupPhoto, allowGroup: Boolean): Boolean {
            if (photo.id in usedIds) return false
            if (photo.duplicateGroup != null && photo.duplicateGroup in usedGroups) return false
            if (!isQualityEligible(photo)) return false
            if (photo.isGroupPhoto && (!allowGroup || groupPhotosPlaced >= config.maxGroupPhotos)) return false
            return true
        }

        // 2. Slot 0: main photo — clear, solo, high-quality face photo; group photo is NEVER first.
        if (placed[0] == null) {
            val mainCandidates = canonicalPhotos.filter { isAvailable(it, allowGroup = false) }
            val chosenMain = mainCandidates.minWithOrNull(
                compareByDescending<LineupPhoto> { mainTier(it) }
                    .thenByDescending { if (PhotoCategory.PRIMARY in it.categories) 1 else 0 }
                    .thenByDescending { baseScores.getValue(it.id) }
                    .thenByDescending { it.qualityScore ?: 0 }
                    .thenBy { it.id },
            )
            if (chosenMain != null) {
                val reason = if (mainTier(chosenMain) >= 3) SlotReason.STRONG_MAIN_FACE else SlotReason.FALLBACK_MAIN
                place(0, chosenMain, reason)
            }
        }

        // 3. Early full-body slot (slot 1 or 2 if open and no full-body placed yet).
        val earlyFullBodyWindow = (1 until minOf(slotCount, 3)).filter { placed[it] == null }
        val hasEarlyFullBody = (0 until minOf(slotCount, 3)).any { idx ->
            placed[idx]?.photoId?.let { PhotoCategory.FULL_BODY in byId.getValue(it).categories } == true
        }
        if (earlyFullBodyWindow.isNotEmpty() && !hasEarlyFullBody) {
            val fullBodyCandidates = canonicalPhotos.filter {
                PhotoCategory.FULL_BODY in it.categories && isAvailable(it, allowGroup = false)
            }
            val bestFullBody = fullBodyCandidates.minWithOrNull(
                compareByDescending<LineupPhoto> { if (it.isSoloPhoto) 1 else 0 }
                    .thenByDescending { baseScores.getValue(it.id) }
                    .thenByDescending { it.qualityScore ?: 0 }
                    .thenBy { it.id },
            )
            if (bestFullBody != null) {
                place(earlyFullBodyWindow.first(), bestFullBody, SlotReason.EARLY_FULL_BODY)
            }
        }

        // 4. Fill remaining open slots greedily for balanced category spread.
        for (slotIdx in 0 until slotCount) {
            if (placed[slotIdx] != null) continue
            val allowGroup = slotIdx > 0 && groupPhotosPlaced < config.maxGroupPhotos
            val prevCategories = if (slotIdx > 0) {
                placed[slotIdx - 1]?.photoId?.let { byId.getValue(it).categories } ?: emptySet()
            } else {
                emptySet()
            }

            val candidates = canonicalPhotos.filter { isAvailable(it, allowGroup = allowGroup) }
            val chosen = candidates.minWithOrNull(
                compareByDescending<LineupPhoto> { candidate ->
                    slotUtility(candidate, baseScores.getValue(candidate.id), usedCategories, prevCategories, config)
                }
                    .thenByDescending { baseScores.getValue(it.id) }
                    .thenByDescending { it.qualityScore ?: 0 }
                    .thenBy { it.id },
            ) ?: continue

            val addsNewCategory = chosen.categories.any { it !in usedCategories }
            val reason = if (addsNewCategory) SlotReason.ADDS_CATEGORY_VARIETY else SlotReason.HIGH_QUALITY_FILL
            place(slotIdx, chosen, reason)
        }

        val finalSlots = placed.filterNotNull()
        val missing = suggestMissingCategories(finalSlots, byId, slotCount)
        val unused = classifyUnused(canonicalPhotos, usedIds, usedGroups, groupPhotosPlaced, finalSlots, config)

        return LineupPlan(
            slots = finalSlots,
            missingCategories = missing,
            unused = unused,
        )
    }

    private fun mainTier(photo: LineupPhoto): Int = when {
        photo.isSoloPhoto && photo.faceClearlyVisible == true -> 3
        photo.isSoloPhoto && photo.faceClearlyVisible != false -> 2
        photo.faceCount == null && photo.faceClearlyVisible == true -> 2
        photo.faceCount == null && photo.faceClearlyVisible != false -> 1
        else -> 0
    }

    private fun computeBaseScore(photo: LineupPhoto, referenceTime: Instant?, config: LineupConfig): Double {
        val quality = photo.qualityScore?.toDouble() ?: DEFAULT_QUALITY_FALLBACK
        val craftScore = if (photo.aiRating != null) {
            0.55 * quality + 0.45 * photo.aiRating
        } else {
            quality
        }
        val favBonus = if (photo.favorite) config.favoriteBonus else 0.0
        val faceBonus = if (photo.faceClearlyVisible == true) 4.0 else 0.0
        val recencyBonus = if (photo.takenAt != null && referenceTime != null) {
            val age = Duration.between(photo.takenAt, referenceTime)
            when {
                age.isNegative || age <= RECENT_WINDOW -> config.recentBonus
                age <= MEDIUM_RECENT_WINDOW -> config.recentBonus * 0.5
                else -> 0.0
            }
        } else {
            0.0
        }
        return craftScore + favBonus + faceBonus + recencyBonus
    }

    private fun slotUtility(
        photo: LineupPhoto,
        baseScore: Double,
        usedCategories: Set<PhotoCategory>,
        prevCategories: Set<PhotoCategory>,
        config: LineupConfig,
    ): Double {
        var score = baseScore
        if (photo.categories.isNotEmpty()) {
            val hasNew = photo.categories.any { it !in usedCategories }
            score += if (hasNew) config.newCategoryBonus else -config.repeatCategoryPenalty
            if (prevCategories.isNotEmpty() && photo.categories.any { it in prevCategories }) {
                score -= config.adjacentCategoryPenalty
            }
        }
        // Mild preference for solo photos over group photos when scores are similar.
        if (photo.isGroupPhoto) score -= 4.0
        return score
    }

    private fun suggestMissingCategories(
        slots: List<LineupSlot>,
        byId: Map<String, LineupPhoto>,
        slotCount: Int,
    ): List<MissingCategory> = buildList {
        val placedPhotos = slots.map { byId.getValue(it.photoId) }
        val categories = placedPhotos.flatMap { it.categories }.toSet()

        val mainPhoto = slots.firstOrNull { it.slotIndex == 0 }?.let { byId.getValue(it.photoId) }
        if (mainPhoto == null || !mainPhoto.isSoloPhoto || mainPhoto.faceClearlyVisible != true) {
            add(MissingCategory.CLEAR_SOLO_MAIN)
        }
        if (slotCount >= 2 && PhotoCategory.FULL_BODY !in categories) {
            add(MissingCategory.FULL_BODY)
        }
        val lifestyleCategories = setOf(
            PhotoCategory.HOBBIES,
            PhotoCategory.TRAVEL,
            PhotoCategory.OUTDOORS,
            PhotoCategory.SPORTS_FITNESS,
            PhotoCategory.PETS,
        )
        if (slotCount >= 3 && categories.none { it in lifestyleCategories }) {
            add(MissingCategory.LIFESTYLE_VARIETY)
        }
        if (slotCount >= 4 && PhotoCategory.EVERYDAY !in categories && PhotoCategory.VIBE !in categories) {
            add(MissingCategory.EVERYDAY_OR_CANDID)
        }
        if (slotCount >= 5 && PhotoCategory.SOCIAL !in categories) {
            add(MissingCategory.SOCIAL)
        }
    }

    private fun classifyUnused(
        canonicalPhotos: List<LineupPhoto>,
        usedIds: Set<String>,
        usedGroups: Set<String>,
        groupPhotosPlaced: Int,
        finalSlots: List<LineupSlot>,
        config: LineupConfig,
    ): List<UnusedPhoto> = buildList {
        val mainUnfilled = finalSlots.none { it.slotIndex == 0 }
        for (photo in canonicalPhotos) {
            if (photo.id in usedIds) continue
            val reason = when {
                photo.duplicateGroup != null && photo.duplicateGroup in usedGroups -> UnusedReason.DUPLICATE
                (photo.qualityScore ?: DEFAULT_QUALITY_FALLBACK.toInt()) < config.minQualityScore -> UnusedReason.LOW_QUALITY
                photo.isGroupPhoto && groupPhotosPlaced >= config.maxGroupPhotos -> UnusedReason.GROUP_PHOTO_LIMIT
                photo.isGroupPhoto && mainUnfilled && finalSlots.isEmpty() -> UnusedReason.GROUP_PHOTO_NOT_FOR_MAIN
                else -> UnusedReason.LINEUP_FULL
            }
            add(UnusedPhoto(photo.id, reason))
        }
    }
}
