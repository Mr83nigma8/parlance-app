package app.parlance.feature.photos

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import app.parlance.core.photoquality.DifferenceHash
import app.parlance.core.photoquality.DuplicateGrouper
import app.parlance.core.photoquality.ImageDownscaler
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a scan keeps about one photo: a few numbers, never the picture. [faces] is null when it wasn't looked for. */
@Serializable
internal data class ScannedPhoto(val score: Int, val hash: Long, val faces: Int? = null)

/** Results by [PhonePhoto.key], so a stopped scan goes on where it was and the next one checks only new photos. */
@Serializable
private class StoredScan(val version: Int, val photos: Map<String, ScannedPhoto>)

// Direct decoding to analysis size changes resampling, hashes and possibly face counts.
private const val SCAN_VERSION = 2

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

/** Validate source dimensions before multiplication or allocation, allowing a 200 MP camera.
 * The analyzer would shrink to 512 anyway. Always request at most half the source long side.
 */
internal fun scanTarget(width: Int, height: Int): Pair<Int, Int>? {
    if (width !in 2..32_768 || height !in 2..32_768 || width.toLong() * height > 256_000_000L) return null
    val longest = maxOf(width, height)
    val side = minOf(ImageDownscaler.DEFAULT_MAX_LONG_SIDE, longest / 2)
    val scale = side.toDouble() / longest
    return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
}

private const val MIB = 1024L * 1024
private const val WORKER_LIMIT = 4

/** Leave room for the UI and shortlist. Budget includes native decoder scratch space,
 * bitmap, ARGB and luma arrays, face detection and the cost of opening a provider.
 */
internal fun scanParallelism(cores: Int, available: Long): Int {
    val byMemory = ((available.coerceAtLeast(0) - 48 * MIB) / (24 * MIB)).coerceIn(1, WORKER_LIMIT.toLong())
    return minOf((cores - 1).coerceAtLeast(1), byMemory.toInt())
}

/** Registered only during a scan. Pressure sticks until it ends. Let current reads finish
 * and start no new ones until the new limit permits it.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
internal class ScanBudget(
    private val context: Context? = null,
    private val cores: Int = Runtime.getRuntime().availableProcessors(),
    private val headroom: () -> Long = {
        val runtime = Runtime.getRuntime()
        runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
    },
) : ComponentCallbacks2, AutoCloseable {
    @Volatile private var pressured = false
    private val systemBudget: Long

    init {
        val manager = context?.getSystemService(ActivityManager::class.java)
        systemBudget = if (manager == null) Long.MAX_VALUE else {
            val info = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(info)
            if (info.lowMemory || manager.isLowRamDevice) pressured = true
            info.availMem - info.threshold
        }
        context?.registerComponentCallbacks(this)
    }

    fun limit(): Int = if (pressured) 1 else scanParallelism(cores, minOf(headroom(), systemBudget))

    override fun onLowMemory() { pressured = true }
    override fun onTrimMemory(level: Int) { if (level > 0) pressured = true }
    override fun onConfigurationChanged(newConfig: Configuration) = Unit
    override fun close() { context?.unregisterComponentCallbacks(this) }
}

/** Cached rows count toward progress but never toward throughput. */
internal fun scanSecondsLeft(attempts: Int, remaining: Int, elapsedMillis: Long): Long? {
    if (attempts < 5 || elapsedMillis < 1_000 || remaining <= 0) return null
    return ceil(elapsedMillis.toDouble() / attempts * remaining / 1_000).toLong().coerceAtLeast(1)
}

/** Keep a small rolling window. A slow provider occupies one slot without holding up all
 * the others. Only the caller updates the result map and checkpoints it.
 */
internal suspend fun scanPending(
    pending: Iterator<PhonePhoto>,
    limit: () -> Int,
    read: suspend (PhonePhoto) -> ScannedPhoto?,
    accept: suspend (PhonePhoto, ScannedPhoto?) -> Unit,
) = coroutineScope {
    val active = mutableListOf<Deferred<Pair<PhonePhoto, ScannedPhoto?>>>()
    while (active.isNotEmpty() || pending.hasNext()) {
        ensureActive()
        while (active.size < limit().coerceIn(1, WORKER_LIMIT) && pending.hasNext()) {
            val photo = pending.next()
            active += async { photo to read(photo) }
        }
        val completed = select<Int> {
            active.forEachIndexed { index, task -> task.onAwait { index } }
        }
        val (photo, result) = active.removeAt(completed).await()
        accept(photo, result)
    }
}
