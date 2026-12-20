package app.parlance.core.similarity

import javax.crypto.SecretKey
import kotlin.math.abs

/**
 * Inclusive similarity cutoffs. A word-set Jaccard of 0.8 allows reordered phrases.
 * At 0.6 shared words, require 0.35 bigram overlap as evidence of similar phrasing.
 * Character trigram Jaccard of 0.68 handles small spelling changes in longer lines.
 * For live suggestions only, accept a normalized Levenshtein ratio of 0.84 or higher
 * on 6–96 character positions (including spaces). Shorter texts are too easy to conflate.
 * These are surface-form heuristics, not a semantic assessment.
 */
data class SimilarityConfig(
    val words: Double = 0.8,
    val sharedWords: Double = 0.6,
    val wordPairs: Double = 0.35,
    val trigrams: Double = 0.68,
    val edit: Double = 0.84,
    val minLength: Int = 6,
    val maxLength: Int = 96,
) {
    init {
        require(listOf(words, sharedWords, wordPairs, trigrams, edit).all { it > 0 && it <= 1 })
        require(minLength > 0 && maxLength >= minLength)
    }
}

enum class Reason { SAME, EMOJI_CHANGE, WORDS, WORD_PAIRS, CHARACTERS, EDIT_DISTANCE }
enum class Repeat { SAME, VERY_SIMILAR, DIFFERENT }

data class Dropped(val index: Int, val matchedIndex: Int, val reason: Reason)

/** Zero-based input indices only. The caller retains its own suggestion text. */
data class Selection(val kept: List<Int>, val dropped: List<Dropped>)

/** Supply a stable, random HMAC-SHA256 key for this history. No secret or opener is generated here. */
class ReplySimilarity(
    private val key: SecretKey,
    private val config: SimilarityConfig = SimilarityConfig(),
) {
    /** Save only sent, non-empty openers. Discard punctuation-only input. */
    fun signature(sent: String): OpenerSignature {
        val text = normalize(sent)
        require(text.tokens.isNotEmpty())
        return OpenerSignature.create(text, key)
    }

    /** Compare one draft with this person's history. A later exact hit outranks an earlier fuzzy hit. */
    fun check(draft: String, history: Collection<OpenerSignature>): Repeat {
        if (history.isEmpty()) return Repeat.DIFFERENT
        val text = normalize(draft)
        if (text.tokens.isEmpty()) return Repeat.DIFFERENT
        val candidate = OpenerSignature.create(text, key)
        var best = Repeat.DIFFERENT
        for (sent in history) {
            when (candidate.reason(sent, config)) {
                Reason.SAME -> return Repeat.SAME
                null -> Unit
                else -> best = Repeat.VERY_SIMILAR
            }
        }
        return best
    }

    /** Greedy first representative in input order. Only compare with suggestions still displayed. */
    fun dedupe(suggestions: List<String>): Selection {
        require(suggestions.size <= 10)
        val texts = suggestions.map(::normalize)
        val signatures = texts.map { OpenerSignature.create(it, key) }
        val kept = mutableListOf<Int>()
        val dropped = mutableListOf<Dropped>()
        candidates@ for (i in texts.indices) {
            for (first in kept) {
                val reason = signatures[i].reason(signatures[first], config)
                    ?: editReason(texts[i], texts[first])
                    ?: continue
                dropped.add(Dropped(i, first, reason))
                continue@candidates
            }
            kept.add(i)
        }
        return Selection(kept, dropped)
    }

    private fun editReason(first: Normalized, second: Normalized): Reason? {
        if (first.lexical.isEmpty() || second.lexical.isEmpty()) return null
        val a = first.characters
        val b = second.characters
        val length = maxOf(a.size, b.size)
        if (length > config.maxLength || minOf(a.size, b.size) < config.minLength) return null
        if (1.0 - abs(a.size - b.size).toDouble() / length < config.edit) return null

        // One Levenshtein row, bounded by the short-text limit.
        val row = IntArray(b.size + 1) { it }
        for (i in a.indices) {
            var diagonal = row[0]
            row[0] = i + 1
            for (j in b.indices) {
                val above = row[j + 1]
                val replace = diagonal + if (a[i] == b[j]) 0 else 1
                row[j + 1] = minOf(above + 1, row[j] + 1, replace)
                diagonal = above
            }
        }
        val ratio = 1.0 - row.last().toDouble() / length
        return if (ratio >= config.edit) Reason.EDIT_DISTANCE else null
    }

    override fun toString() = "ReplySimilarity(redacted)"
}
