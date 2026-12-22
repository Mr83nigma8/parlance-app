package app.parlance.core.framepick

import app.parlance.core.photoquality.ArgbImage

enum class PickReason { SINGLE_FRAME, SETTLED, SCROLL, SCENE_CHANGE }
enum class FrameFlag { GAP }

/** Zero-based segment. GAP means coverage from the preceding pick in this segment is uncertain. */
data class PickedFrame(
    val timestampUs: Long,
    val segment: Int,
    val reason: PickReason,
    val flags: Set<FrameFlag>,
) {
    override fun toString() = "PickedFrame(redacted)"
}

/** Disjoint counts. Each input is either in [frames] or in exactly one omission bucket. */
class PickResult internal constructor(
    val frames: List<PickedFrame>,
    val blurry: Int,
    val moving: Int,
    val sameStretch: Int,
    val duplicates: Int,
    val overlap: Int,
    /** Useful distinct stops excluded specifically by the configured maximum. */
    val leftOut: Int,
) {
    val omitted: Int get() = blurry + moving + sameStretch + duplicates + overlap + leftOut
    val received: Int get() = frames.size + omitted
    override fun toString() = "PickResult(kept=${frames.size}, omitted=$omitted)"
}

/**
 * One picker per recording, called serially in strictly increasing presentation time (microseconds).
 * Sample often enough to see a pause twice. A single clear input is allowed on its own.
 * The caller can reuse its pixel buffer immediately after [add]. Decode chosen times again for review.
 */
class FramePicker(private val maxFrames: Int = 30) {
    init { require(maxFrames > 0) }

    private val stops = mutableListOf<Stop>()
    private var previous: Sample? = null
    private var anchor: Sample? = null
    private var best: Sample? = null
    private var stretchSize = 0
    private var lastStop: Sample? = null
    private var segment = 0
    private var span = 0
    private var position = 0L
    private var travel: Long? = 0L
    private var received = 0
    private var blurry = 0
    private var moving = 0
    private var sameStretch = 0
    private var duplicates = 0
    private var result: PickResult? = null

    fun add(timestampUs: Long, frame: ArgbImage) {
        check(result == null) { "Frame selection has ended." }
        val prior = previous
        require(timestampUs >= 0 && (prior == null || timestampUs > prior.timestampUs)) {
            "Expected increasing non-negative presentation times."
        }
        val sample = Sample.read(timestampUs, frame)
        // Compare with the first frame too, so small consecutive changes cannot accumulate silently.
        if (prior != null && (!prior.stationary(sample) || !checkNotNull(anchor).stationary(sample))) {
            closeStretch()
            travel = travel?.let { distance -> prior.rows.shiftTo(sample.rows)?.let { distance + it } }
            anchor = null
        }
        if (anchor == null) anchor = sample
        previous = sample
        received++
        stretchSize++
        if (sample.sharpness < MIN_SHARPNESS) {
            blurry++
        } else {
            val winner = best
            if (winner != null) sameStretch++
            if (winner == null || sample.sharpness > winner.sharpness) best = sample
        }
    }

    /** Finalizes the last pause and releases all fingerprints and row signatures. */
    fun finish(): PickResult {
        result?.let { return it }
        closeStretch(singleFrame = received == 1)
        val useful = cover(stops)
        val frames = spread(useful, maxFrames, singleFrame = received == 1)
        val output = PickResult(
            frames, blurry, moving, sameStretch, duplicates,
            overlap = stops.size - useful.size,
            leftOut = useful.size - frames.size,
        )
        previous = null
        anchor = null
        lastStop = null
        stops.clear()
        result = output
        return output
    }

    private fun closeStretch(singleFrame: Boolean = false) {
        val winner = best
        val settled = stretchSize >= 2 || singleFrame
        best = null
        stretchSize = 0
        if (winner == null) return
        if (!settled) {
            moving++
            return
        }

        val prior = lastStop
        if (prior != null) {
            val sameSize = prior.fingerprint.width == winner.fingerprint.width &&
                prior.fingerprint.height == winner.fingerprint.height
            val distance = when {
                !sameSize -> null
                prior.stationary(winner) -> 0L
                travel != null -> travel
                else -> prior.rows.shiftTo(winner.rows)?.toLong()
            }
            if (distance != null) {
                position += distance
            } else {
                if (prior.fingerprint.differentScene(winner.fingerprint)) segment++
                span++
                position = 0L
            }
        }
        lastStop = winner
        travel = 0L

        // Keep tracking position through a revisit even though it needs no second screenshot.
        if (stops.any { it.fingerprint.matches(winner.fingerprint) }) {
            duplicates++
        } else {
            stops.add(Stop(winner.timestampUs, winner.fingerprint, segment, span, position, winner.rows.height))
        }
    }

    private companion object {
        // Variance of the Laplacian on the shared 0..255 scale, matching photoquality's blur floor.
        const val MIN_SHARPNESS = 45.0
    }
}
