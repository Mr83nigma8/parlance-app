package app.parlance.core.stitch

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** A cut message's two halves are joined only when at least this many characters repeat exactly. */
private const val MIN_SEAM = 12

/** One reading of a message, with the form of its text that comparisons use. */
internal class Reading(val sender: StitchSender, val text: String, val time: String?, val cutTop: Boolean, val cutBottom: Boolean) {
    val key: String = comparable(text)
    val timeKey: String? = time?.let(::comparable)?.takeIf { it.isNotEmpty() }
    val cut: Boolean get() = cutTop || cutBottom
}

internal fun ReadMessage.toReading() = Reading(sender, text.trim(), timeLabel, cutTop, cutBottom)

/** Two readings that may be the same message: [chars] of them agree, with [errors] wrong characters. */
internal class Agreement(val chars: Int, val errors: Int)

/**
 * Text without what readings often get wrong: case, spacing, punctuation, emoji variants and skin
 * tones. Text that's only punctuation is kept, so "?" and "!!" stay different.
 */
internal fun comparable(text: String): String {
    val folded = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    val kept = StringBuilder(folded.length)
    var at = 0
    while (at < folded.length) {
        val point = folded.codePointAt(at)
        at += Character.charCount(point)
        if (!isIgnored(point)) kept.appendCodePoint(point)
    }
    return if (kept.isEmpty()) folded.filterNot { it.isWhitespace() } else kept.toString()
}

private fun isIgnored(point: Int): Boolean {
    if (point in 0x1F3FB..0x1F3FF) return true
    return when (Character.getType(point).toByte()) {
        Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
        Character.CONTROL, Character.FORMAT, Character.NON_SPACING_MARK,
        Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
        Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
        Character.OTHER_PUNCTUATION,
        -> true
        else -> false
    }
}

/** How [a] and [b] agree if they may be the same message, or null. Senders aren't compared. */
internal fun agreement(a: Reading, b: Reading): Agreement? {
    if (a.timeKey != null && b.timeKey != null && a.timeKey != b.timeKey) return null
    sameText(a.key, b.key)?.let { return it }
    return when {
        !a.cut && !b.cut -> null
        !a.cut -> fragmentOf(b, a.key)
        !b.cut -> fragmentOf(a, b.key)
        a.cutTop == b.cutTop && a.cutBottom == b.cutBottom ->
            if (a.key.length <= b.key.length) fragmentOf(a, b.key) else fragmentOf(b, a.key)
        else -> maxOf(seam(a, b), seam(b, a)).takeIf { it > 0 }?.let { Agreement(it, 0) }
    }
}

/** [part]'s text at the edge of [whole] where a cut message would leave it. */
private fun fragmentOf(part: Reading, whole: String): Agreement? {
    val key = part.key
    if (key.length > whole.length) return null
    return when {
        part.cutTop && part.cutBottom -> if (key in whole) Agreement(key.length, 0) else null
        part.cutTop -> sameText(key, whole.takeLast(key.length))
        else -> sameText(key, whole.take(key.length))
    }
}

/**
 * How many characters the end of [upper] shares with the start of [lower], when [upper] lost its end
 * and [lower] its beginning: the two halves of a message taller than the screen. 0 when too few.
 */
private fun seam(upper: Reading, lower: Reading): Int {
    if (!upper.cutBottom || !lower.cutTop) return 0
    val longest = minOf(upper.text.length, lower.text.length)
    return (longest downTo MIN_SEAM).firstOrNull { upper.text.regionMatches(upper.text.length - it, lower.text, 0, it) } ?: 0
}

/** Wrong characters allowed in text this long. Short words differ by a letter too often to allow any. */
private fun allowedErrors(length: Int): Int = when {
    length < 5 -> 0
    length < 12 -> 1
    else -> 2
}

private fun sameText(a: String, b: String): Agreement? {
    if (a == b) return Agreement(a.length, 0)
    val allowed = allowedErrors(minOf(a.length, b.length))
    if (allowed == 0 || abs(a.length - b.length) > allowed) return null
    // A different number is a different message: "at 7" isn't a misread "at 8".
    if (a.filter { it.isDigit() } != b.filter { it.isDigit() }) return null
    val errors = editDistance(a, b, allowed) ?: return null
    return Agreement(minOf(a.length, b.length), errors)
}

/** Letters to add, drop or change to turn [a] into [b], or null when it takes more than [limit]. */
internal fun editDistance(a: String, b: String, limit: Int): Int? {
    if (abs(a.length - b.length) > limit) return null
    val far = limit + 1
    var above = IntArray(b.length + 1) { minOf(it, far) }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1) { far }
        if (i <= limit) row[0] = i
        var best = row[0]
        for (j in maxOf(1, i - limit)..minOf(b.length, i + limit)) {
            val change = above[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            row[j] = minOf(change, above[j] + 1, row[j - 1] + 1).coerceAtMost(far)
            best = minOf(best, row[j])
        }
        if (best > limit) return null
        above = row
    }
    return above[b.length].takeIf { it <= limit }
}

/** The fuller of two agreeing readings, or both halves of a tall message joined where they repeat. */
internal fun fuller(a: Reading, b: Reading): Reading {
    val time = a.time ?: b.time
    fun of(from: Reading) = Reading(from.sender, from.text, time, from.cutTop, from.cutBottom)
    if (!a.cut) return of(a)
    if (!b.cut) return of(b)
    if (a.cutTop != b.cutTop || a.cutBottom != b.cutBottom) {
        join(a, b, time)?.let { return it }
        join(b, a, time)?.let { return it }
    }
    return of(if (b.key.length > a.key.length) b else a)
}

private fun join(upper: Reading, lower: Reading, time: String?): Reading? {
    val shared = seam(upper, lower)
    if (shared == 0) return null
    return Reading(upper.sender, upper.text + lower.text.drop(shared), time, upper.cutTop, lower.cutBottom)
}
