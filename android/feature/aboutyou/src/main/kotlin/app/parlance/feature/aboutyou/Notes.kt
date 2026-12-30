package app.parlance.feature.aboutyou

import kotlinx.serialization.Serializable

/** Everything he told Parlance about himself. [toString] shows only how much. */
@Serializable
internal data class StoredNotes(
    val schemaVersion: Int = 1,
    val notes: List<StoredNote> = emptyList(),
    /** Ideas may use them. Turning it off keeps the notes. */
    val inUse: Boolean = true,
) {
    override fun toString(): String = "StoredNotes(${notes.size}, inUse=$inUse)"
}

/**
 * One thing about him.
 *
 * @property topic the heading it came under, such as "What I'm looking for", or null.
 * @property pasted it's from an assistant's answer, so the next answer replaces it. False once he typed or changed it.
 */
@Serializable
internal data class StoredNote(val text: String, val topic: String? = null, val pasted: Boolean = false) {
    override fun toString(): String = "StoredNote(${text.length} characters)"
}

internal object NoteLimits {
    /** As many as go along with one request. */
    const val MAX_NOTES = 80
    const val MAX_LENGTH = 300
    const val MAX_TOPIC_LENGTH = 40
}

/** The same thing said twice, whatever its capitals and punctuation. */
private fun StoredNote.key(): String = text.lowercase().filter { it.isLetterOrDigit() }

private fun List<StoredNote>.once(): List<StoredNote> = filter { it.key().isNotEmpty() }.distinctBy { it.key() }.take(NoteLimits.MAX_NOTES)

/**
 * With an assistant's new answer in place of its last one. What he typed or changed himself stays, and comes
 * first, so it's never what doesn't fit.
 */
internal fun StoredNotes.withAnswer(answer: List<StoredNote>): StoredNotes =
    copy(notes = (notes.filterNot { it.pasted } + answer.map { it.copy(pasted = true) }).once())

/** With one of his own, above the rest of its topic. */
internal fun StoredNotes.withTyped(text: String): StoredNotes {
    val note = StoredNote(text.onOneLine().take(NoteLimits.MAX_LENGTH).trim())
    return if (note.text.isEmpty()) this else copy(notes = (listOf(note) + notes).once())
}

/** With [note] saying [text] instead, which makes it his. Nothing left of it takes it out. */
internal fun StoredNotes.withChanged(note: StoredNote, text: String): StoredNotes {
    val changed = text.onOneLine().take(NoteLimits.MAX_LENGTH).trim()
    if (changed.isEmpty()) return without(note)
    return copy(notes = notes.map { if (it == note) it.copy(text = changed, pasted = false) else it }.once())
}

internal fun StoredNotes.without(note: StoredNote): StoredNotes = copy(notes = notes - note)

private val SPACES = Regex("\\s+")

internal fun String.onOneLine(): String = replace(SPACES, " ").trim()

/**
 * The notes in an assistant's answer, whatever it looks like: headings with bullets, as the question asks
 * for, a plain list, or a few paragraphs. Greetings, closing lines and Markdown are left out. Pure logic,
 * nothing is sent.
 */
internal fun notesFrom(answer: String): List<StoredNote> {
    val lines = answer.lines().map(::Line).filterNot { it.isNothing }
    val found = if (lines.count { it.bullet } >= 2) fromBullets(lines) else fromText(lines)
    return found
        .map { it.copy(text = it.text.shortened()) }
        .filterNot { SAYS_NOTHING.matches(it.text) }
        .once()
}

private fun fromBullets(lines: List<Line>): List<StoredNote> {
    val notes = ArrayList<StoredNote>()
    var topic: String? = null
    // "Music:" with its own bullets below, each of which needs the word to make sense.
    var above: Line? = null
    lines.forEachIndexed { index, line ->
        if (!line.bullet) {
            val leads = lines.getOrNull(index + 1)?.bullet == true
            if (line.heading || (leads && line.text.length <= NoteLimits.MAX_TOPIC_LENGTH)) topic = line.asTopic()
            above = null
            return@forEachIndexed
        }
        if (above != null && line.indent <= above!!.indent) above = null
        val below = lines.getOrNull(index + 1)
        if (line.text.endsWith(':') && below?.bullet == true && below.indent > line.indent) {
            above = line
            return@forEachIndexed
        }
        notes += StoredNote(above?.let { "${it.text} ${line.text}" } ?: line.text, topic)
    }
    return notes
}

private fun fromText(lines: List<Line>): List<StoredNote> {
    val notes = ArrayList<StoredNote>()
    var topic: String? = null
    val prose = lines.size <= FEW_LINES || lines.any { it.text.length > NoteLimits.MAX_LENGTH }
    for (line in lines) {
        when {
            line.heading || (line.text.endsWith(':') && line.text.length <= NoteLimits.MAX_TOPIC_LENGTH) -> topic = line.asTopic()
            // "Here's what I know about you:" and the like.
            line.text.endsWith(':') -> Unit
            prose -> line.text.split(SENTENCE_END).filter { it.isNotBlank() }.mapTo(notes) { StoredNote(it.trim(), topic) }
            else -> notes += StoredNote(line.text, topic)
        }
    }
    return notes
}

private const val FEW_LINES = 4
private val SENTENCE_END = Regex("(?<=[.!?])\\s+(?=\\p{Lu})")
private val BULLET = Regex("^(?:[-*•‣◦▪–—·]|\\d{1,2}[.)])\\s+(?:\\[[ xX]]\\s+)?")
private val HEADING_MARK = Regex("^#{1,6}\\s+")
private val ALL_BOLD = Regex("^(\\*\\*|__).+\\1:?$")
private val RULER = Regex("^([-*_=])\\1{2,}$")
private val LINK = Regex("\\[([^\\[\\]]+)]\\([^()\\s]+\\)")
private val EMPHASIS = Regex("\\*\\*|__|`|(?<!\\w)[*_](?=\\S)|(?<=\\S)[*_](?!\\w)")
private val SAYS_NOTHING = Regex("(?i)^(?:none|n/?a|unknown|nothing\\b.*|not (?:mentioned|known|specified|sure|shared)\\b.*|no (?:information|info|data)\\b.*)\\.?$")

/** One line of an answer without its Markdown. */
private class Line(raw: String) {
    val indent: Int = raw.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 4 else 1.toInt() }
    private val trimmed = raw.trim()
    val bullet: Boolean = BULLET.containsMatchIn(trimmed) && !RULER.matches(trimmed)
    val heading: Boolean = !bullet && (HEADING_MARK.containsMatchIn(trimmed) || ALL_BOLD.matches(trimmed))
    val text: String = trimmed.replace(BULLET, "").replace(HEADING_MARK, "").replace(LINK, "$1").replace(EMPHASIS, "").onOneLine()
    val isNothing: Boolean = text.isEmpty() || RULER.matches(trimmed) || trimmed.startsWith("```")

    fun asTopic(): String? = text.trimEnd(':', ' ').take(NoteLimits.MAX_TOPIC_LENGTH).trim().takeIf { it.isNotEmpty() }
}

/** At most [NoteLimits.MAX_LENGTH] characters, ending with a whole word. */
private fun String.shortened(): String {
    if (length <= NoteLimits.MAX_LENGTH) return this
    val cut = take(NoteLimits.MAX_LENGTH)
    return cut.substringBeforeLast(' ', cut).trimEnd(',', ';', ' ')
}
