package app.parlance.core.similarity

import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * In-memory, keyed features only. Use an independent secret per conversation and scope history to
 * that person. Never log or publish signatures. Matching features reveal equality, and somebody
 * with the key can test guesses. A new key requires a new history.
 */
class OpenerSignature private constructor(
    private val exact: ByteArray,
    private val wordsOnly: ByteArray?,
    private val words: LongArray,
    private val pairs: LongArray,
    private val triples: LongArray,
) {
    internal fun reason(other: OpenerSignature, config: SimilarityConfig): Reason? {
        if (exact.contentEquals(other.exact)) return Reason.SAME
        // Different emoji-only messages must not collapse to the same empty sentence.
        if (wordsOnly == null || other.wordsOnly == null) return null
        if (wordsOnly.contentEquals(other.wordsOnly)) return Reason.EMOJI_CHANGE
        val wordScore = jaccard(words, other.words)
        if (wordScore >= config.words) return Reason.WORDS
        if (wordScore >= config.sharedWords && jaccard(pairs, other.pairs) >= config.wordPairs) {
            return Reason.WORD_PAIRS
        }
        if (jaccard(triples, other.triples) >= config.trigrams) return Reason.CHARACTERS
        return null
    }

    override fun toString() = "OpenerSignature(redacted)"

    internal companion object {
        fun create(text: Normalized, key: SecretKey): OpenerSignature {
            val mac = Mac.getInstance("HmacSHA256").apply { init(key) }

            // Separate domains for exact, lexical, word, word-pair and character features.
            fun tag(domain: Byte, value: String): ByteArray {
                mac.update(domain)
                return mac.doFinal(value.toByteArray(Charsets.UTF_8))
            }

            // Only the fuzzy set comparisons use truncated tags. Exact equality uses the full tag.
            fun grams(domain: Byte, units: List<String>, width: Int, separator: String): LongArray {
                val unique = units.windowed(width) { it.joinToString(separator) }.toSet()
                return unique.map { gram ->
                    val bytes = tag(domain, gram)
                    var number = 0L
                    for (i in 0 until Long.SIZE_BYTES) {
                        number = (number shl 8) or (bytes[i].toLong() and 255L)
                    }
                    number
                }.toLongArray().apply { sort() }
            }

            return OpenerSignature(
                exact = tag(1, text.tokens.joinToString(" ")),
                wordsOnly = text.lexical.takeIf { it.isNotEmpty() }?.let { tag(2, it.joinToString(" ")) },
                words = grams(3, text.tokens, 1, " "),
                pairs = grams(4, text.tokens, 2, " "),
                triples = grams(5, text.characters, 3, ""),
            )
        }
    }
}

/** Sorted distinct sets let the entire history scan run without allocating per pair. */
private fun jaccard(a: LongArray, b: LongArray): Double {
    if (a.isEmpty() || b.isEmpty()) return 0.0
    var left = 0
    var right = 0
    var shared = 0
    while (left < a.size && right < b.size) {
        when {
            a[left] < b[right] -> left++
            a[left] > b[right] -> right++
            else -> {
                shared++
                left++
                right++
            }
        }
    }
    return shared.toDouble() / (a.size + b.size - shared)
}
