package app.parlance.core.stitch

import java.util.TreeMap

/** A message this long can count as shared even when the readings disagree about who sent it. */
private const val TELLING = 12

/** A single shared message must be this long to prove an overlap, or [TELLING] with the same time. */
private const val TELLING_ALONE = 24

/** Several shared messages must hold this much text between them, unless three or more differ. */
private const val TELLING_TOGETHER = 8

/**
 * Joins the readings of a long scroll into one conversation. Each batch is lined up with the one
 * before it, and messages are folded together only when every message in the shared stretch agrees
 * and there's enough of it to be sure. Otherwise both are kept with a gap between them, so a
 * message sent twice is never lost: a visible repeat is better than a missing message.
 */
object ConversationStitcher {

    /**
     * @param batches in the order they were on the screen while recording.
     * @param direction which way he scrolled, when known. It decides the order across gaps and
     *   settles ties. Where batches overlap, the overlap still decides, so scrolling back a little
     *   doesn't repeat anything.
     */
    fun stitch(batches: List<ReadBatch>, direction: ScrollDirection? = null): StitchResult {
        val read = batches.map { batch -> batch.messages.filter { it.text.isNotBlank() }.map { it.toReading() } }
            .filter { it.isNotEmpty() }
        val overlaps = read.zipWithNext(::bestOverlaps)

        // Above zero: more batches moved down than up.
        val seen = overlaps.map { best ->
            when (best.map { it.direction }.toSet().singleOrNull()) {
                ScrollDirection.DOWN -> 1
                ScrollDirection.UP -> -1
                null -> 0
            }
        }.sum()
        val way = direction ?: if (seen < 0) ScrollDirection.UP else ScrollDirection.DOWN
        val source = when {
            direction != null -> DirectionSource.OVERRIDE
            seen != 0 -> DirectionSource.OVERLAP
            else -> DirectionSource.ASSUMED
        }

        val stretches = ArrayList<Stretch>()
        read.forEachIndexed { index, readings ->
            val best = if (index == 0) emptyList() else overlaps[index - 1]
            val overlap = best.firstOrNull { it.direction == way } ?: best.firstOrNull()
            if (overlap == null || !stretches.last().add(readings, overlap.offset)) stretches += Stretch(readings)
        }
        if (way == ScrollDirection.UP) stretches.reverse()

        val messages = ArrayList<StitchedMessage>()
        val gaps = ArrayList<Int>()
        for (stretch in stretches) {
            if (messages.isNotEmpty()) gaps += messages.size
            stretch.slots.values.mapTo(messages) { it.toMessage() }
        }
        return StitchResult(messages, gaps, stretches.sumOf { it.merged }, way, source)
    }
}

/** Batch b starts [offset] messages below the start of batch a (above it when negative). */
private class Overlap(val offset: Int, val direction: ScrollDirection?, val chars: Int, val errors: Int)

/** The best ways to line [b] up with [a]: usually one, more when they tie, none when nothing's sure. */
private fun bestOverlaps(a: List<Reading>, b: List<Reading>): List<Overlap> {
    val found = (1 - b.size until a.size).mapNotNull { overlapAt(a, b, it) }
    val chars = found.maxOfOrNull { it.chars } ?: return emptyList()
    val longest = found.filter { it.chars == chars }
    val errors = longest.minOf { it.errors }
    return longest.filter { it.errors == errors }
}

private fun overlapAt(a: List<Reading>, b: List<Reading>, offset: Int): Overlap? {
    val shared = maxOf(0, offset) until minOf(a.size, offset + b.size)
    var chars = 0
    var errors = 0
    val different = HashSet<String>()
    for (index in shared) {
        val first = a[index]
        val second = b[index - offset]
        val agreement = agreement(first, second) ?: return null
        errors += agreement.errors
        // Short messages that disagree about the sender may well be two people's: they prove nothing.
        if (sendersDisagree(first.sender, second.sender) && agreement.chars < TELLING) continue
        chars += agreement.chars
        different += first.key
    }
    val sure = if (shared.first == shared.last) {
        provesAlone(a, b, a[shared.first], b[shared.first - offset])
    } else {
        different.size >= 3 || (different.size == 2 && chars >= TELLING_TOGETHER)
    }
    if (!sure) return null
    val below = offset + b.size - a.size
    val direction = when {
        offset == 0 && below == 0 -> null
        offset >= 0 && below >= 0 -> ScrollDirection.DOWN
        offset <= 0 && below <= 0 -> ScrollDirection.UP
        else -> null
    }
    return Overlap(offset, direction, chars, errors)
}

/** One shared message, with nothing around it to confirm it: long, read alike, and the only candidate. */
private fun provesAlone(a: List<Reading>, b: List<Reading>, first: Reading, second: Reading): Boolean {
    val agreement = agreement(first, second) ?: return false
    if (agreement.errors > 0 || sendersDisagree(first.sender, second.sender)) return false
    val sameTime = first.timeKey != null && first.timeKey == second.timeKey
    if (agreement.chars < (if (sameTime) TELLING else TELLING_ALONE)) return false
    return a.count { agreement(it, second) != null } == 1 && b.count { agreement(first, it) != null } == 1
}

private fun sendersDisagree(a: StitchSender, b: StitchSender): Boolean =
    a != b && a != StitchSender.UNKNOWN && b != StitchSender.UNKNOWN

/** Batches joined without a gap. Each message has a position, which overlapping batches share. */
private class Stretch(first: List<Reading>) {
    val slots = TreeMap<Int, Slot>()
    var merged = 0
        private set
    private var start = 0

    init {
        first.forEachIndexed { index, reading -> slots[index] = Slot(reading) }
    }

    /** Adds a batch [offset] messages from the last one. False, changing nothing, if it doesn't fit all that's there. */
    fun add(readings: List<Reading>, offset: Int): Boolean {
        val top = start + offset
        val fits = readings.withIndex().all { (index, reading) ->
            val slot = slots[top + index]
            slot == null || agreement(slot.reading, reading) != null
        }
        if (!fits) return false
        readings.forEachIndexed { index, reading ->
            val slot = slots[top + index]
            if (slot == null) {
                slots[top + index] = Slot(reading)
            } else {
                slot.merge(reading)
                merged++
            }
        }
        start = top
        return true
    }
}

private class Slot(first: Reading) {
    var reading: Reading = first
        private set
    private val senders = mutableSetOf(first.sender)
    private var readings = 1

    fun merge(other: Reading) {
        reading = fuller(reading, other)
        senders += other.sender
        readings++
    }

    fun toMessage(): StitchedMessage {
        val known = senders - StitchSender.UNKNOWN
        return StitchedMessage(
            sender = known.singleOrNull() ?: StitchSender.UNKNOWN,
            text = reading.text,
            timeLabel = reading.time,
            cutTop = reading.cutTop,
            cutBottom = reading.cutBottom,
            senderConflict = known.size > 1,
            readings = readings,
        )
    }
}
