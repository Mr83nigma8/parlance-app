package app.parlance.core.photolib

import kotlinx.serialization.Serializable

@Serializable
enum class CategoryType {
    PRIMARY, EVERYDAY, FULL_BODY, HOBBIES, TRAVEL, SPORTS_FITNESS, PETS, OUTDOORS,
    PROFESSIONAL_FORMAL, SOCIAL, VIBE, CUSTOM,
}

@Serializable
data class Category(val type: CategoryType, val name: String? = null) {
    init {
        if (type == CategoryType.CUSTOM) {
            require(!name.isNullOrBlank() && name == name.trim())
        } else {
            require(name == null)
        }
    }

    override fun toString() = "Category($type)"
}

@Serializable
enum class Source { DEVICE, CAMERA, GOOGLE_PHOTOS }

/** Caller-assigned local handle. No URI, file, image bytes or picker access. Times are UTC epoch ms. */
@Serializable
data class PhotoRef(
    val id: String,
    val source: Source,
    val addedAtMillis: Long,
    val takenAtMillis: Long? = null,
) {
    init { require(id.isNotBlank()) }

    override fun toString() = "PhotoRef(redacted)"
}

@Serializable
@ConsistentCopyVisibility
data class Photo internal constructor(
    val ref: PhotoRef,
    val favorite: Boolean = false,
    val submitted: Boolean = false,
    val originalId: String? = null,
    val enhancedId: String? = null,
) {
    override fun toString() = "Photo(redacted)"
}

class Comparison internal constructor(val a: Photo, val b: Photo) {
    override fun toString() = "Comparison(redacted)"
}

enum class Change {
    CATEGORY_ADDED, LIMIT_SET, ADDED, FILED, MOVED, REORDERED, REMOVED,
    FAVORITE_SET, PRIMARY_SET, SUBMITTED, UNDONE,
}

enum class Refusal {
    UNKNOWN_CATEGORY, DUPLICATE_CATEGORY, INVALID_LIMIT, FULL, DUPLICATE_ID,
    UNKNOWN_PHOTO, ALREADY_LINKED, NOT_IN_CATEGORY, ALREADY_IN_CATEGORY,
    INVALID_POSITION, UNCHANGED, NOTHING_TO_UNDO,
}

/** Exactly one of change and refusal is set. A refusal leaves even the undo history intact. */
class Edit internal constructor(
    val library: PhotoLibrary,
    val change: Change? = null,
    val refusal: Refusal? = null,
)
