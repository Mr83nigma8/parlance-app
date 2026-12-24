package app.parlance.feature.photos

import app.parlance.core.photoquality.DifferenceHash
import app.parlance.core.photoquality.DuplicateGrouper
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a scan keeps about one photo: a few numbers, never the picture. [faces] is null when it wasn't looked for. */
@Serializable
internal data class ScannedPhoto(val score: Int, val hash: Long, val faces: Int? = null)

/** Results by [PhonePhoto.key], so a stopped scan goes on where it was and the next one checks only new photos. */
@Serializable
private class StoredScan(val version: Int, val photos: Map<String, ScannedPhoto>)

private const val SCAN_VERSION = 1

internal fun Map<String, ScannedPhoto>.toScanJson(): String =
    Json.encodeToString(StoredScan.serializer(), StoredScan(SCAN_VERSION, this))

/** Null if this version can't read it. A scan can always be done again. */
internal fun scanFromJson(json: String): Map<String, ScannedPhoto>? = try {
    Json.decodeFromString(StoredScan.serializer(), json).takeIf { it.version == SCAN_VERSION }?.photos
} catch (unreadable: IllegalArgumentException) {
    null
}

/**
 * The best photos of a scan: ones where a face is easy to see first, then by quality, then newest.
 * Poor ones, near copies of a better one, and near copies of what's [inLibrary] are left out.
 */
internal fun bestOfScan(
    photos: List<PhonePhoto>,
    scanned: Map<String, ScannedPhoto>,
    inLibrary: List<Long>,
    most: Int,
): List<PhonePhoto> {
    val ranked = photos
        .mapNotNull { photo -> scanned[photo.key]?.takeIf { it.score >= LOWEST_USABLE_SCORE }?.let { photo to it } }
        .sortedWith(
            compareByDescending<Pair<PhonePhoto, ScannedPhoto>> { (it.second.faces ?: 0) > 0 }
                .thenByDescending { it.second.score }
                .thenByDescending { it.first.atMillis },
        )
    val taken = inLibrary.toMutableList()
    val best = ArrayList<PhonePhoto>()
    for ((photo, result) in ranked) {
        if (best.size == most) break
        if (taken.any { DifferenceHash.hammingDistance(it, result.hash) <= DuplicateGrouper.DEFAULT_MAX_HAMMING_DISTANCE }) continue
        taken += result.hash
        best += photo
    }
    return best
}
