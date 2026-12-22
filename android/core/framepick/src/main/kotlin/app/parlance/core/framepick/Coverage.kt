package app.parlance.core.framepick

import kotlin.math.abs
import kotlin.math.roundToInt

internal class Stop(
    val timestampUs: Long,
    val fingerprint: Fingerprint,
    val segment: Int,
    val span: Int,
    val position: Long,
    val height: Int,
) {
    fun overlaps(next: Stop): Boolean =
        span == next.span && abs(next.position - position) <= height * 0.85
}

/**
 * Walk each continuous run in order, keeping turns and the last visible tail. Aim for 22% overlap
 * in the scrolling area. Shorter steps are preferable to holes when the available pauses are sparse.
 */
internal fun cover(stops: List<Stop>): List<Stop> {
    val useful = mutableListOf<Stop>()
    var index = 0
    while (index < stops.size) {
        val start = stops[index]
        useful.add(start)
        var chosen = index + 1
        if (chosen >= stops.size) break
        val direction = stops[chosen].position.compareTo(start.position)
        var next = chosen + 1
        while (next < stops.size && start.overlaps(stops[next]) && start.span == stops[chosen].span) {
            val step = stops[next].position.compareTo(stops[next - 1].position)
            if (step != direction || direction == 0) break
            val target = start.height * 0.78
            val here = abs(stops[chosen].position - start.position)
            val there = abs(stops[next].position - start.position)
            if (abs(there - target) > abs(here - target) && next < stops.lastIndex) break
            chosen = next++
        }
        index = chosen
    }
    return useful
}

/** Keep scene starts where possible and space any remaining slots across the useful stops. */
private fun indices(stops: List<Stop>, limit: Int): List<Int> {
    if (stops.size <= limit) return stops.indices.toList()
    if (limit == 1) return listOf(0)
    val starts = stops.indices.filter { it == 0 || stops[it].segment != stops[it - 1].segment }
    if (starts.size >= limit) {
        // Sample distinct scenes, reserving the final slot for the last visible content.
        return List(limit) { slot ->
            if (slot == limit - 1) stops.lastIndex
            else starts[(slot.toDouble() * starts.lastIndex / (limit - 1)).roundToInt()]
        }
    }
    val anchors = if (starts.last() == stops.lastIndex) starts else starts + stops.lastIndex
    val available = stops.size - anchors.size
    val remaining = limit - anchors.size
    val picks = mutableListOf(0)
    var seen = 0
    var used = 0
    for (i in 1..anchors.lastIndex) {
        val start = anchors[i - 1]
        val distance = anchors[i] - start
        seen += distance - 1
        // Round cumulative quotas once, keeping the exact budget even across many short scenes.
        val quota = (seen.toDouble() * remaining / available).roundToInt()
        val steps = quota - used + 1
        for (step in 1..steps) picks.add(start + (step.toDouble() * distance / steps).roundToInt())
        used = quota
    }
    return picks
}

internal fun spread(stops: List<Stop>, limit: Int, singleFrame: Boolean): List<PickedFrame> {
    var prior: Stop? = null
    var segment = 0
    return indices(stops, limit).map { i ->
        val current = stops[i]
        val last = prior
        val reason = when {
            singleFrame -> PickReason.SINGLE_FRAME
            last == null -> PickReason.SETTLED
            last.segment != current.segment -> {
                segment++
                PickReason.SCENE_CHANGE
            }
            else -> PickReason.SCROLL
        }
        val gap = last != null && last.segment == current.segment && !last.overlaps(current)
        prior = current
        PickedFrame(current.timestampUs, segment, reason, if (gap) setOf(FrameFlag.GAP) else emptySet())
    }
}
