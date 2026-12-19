package app.parlance.core.voice

import kotlin.math.max
import kotlin.math.min

/**
 * Blends two [StyleProfile]s with a configurable weight while strictly preserving the privacy
 * guarantee (no new text enters; only already-filtered tokens are re-weighted).
 */
internal object StyleBlender {
    fun blend(
        primary: StyleProfile,
        secondary: StyleProfile,
        secondaryWeight: Double,
        context: String,
    ): StyleProfile {
        require(secondaryWeight.isFinite() && secondaryWeight in 0.0..1.0) {
            "secondaryWeight must be in 0.0..1.0."
        }
        require(context.isNotBlank()) { "Context label must not be blank." }
        val targetContext = context.trim()

        if (primary.messageCount == 0 && secondary.messageCount == 0) {
            return StyleProfile.empty(targetContext)
        }
        if (secondaryWeight == 0.0) return primary.copy(context = targetContext)
        if (secondaryWeight == 1.0) return secondary.copy(context = targetContext)
        if (primary.messageCount == 0) return secondary.copy(context = targetContext)
        if (secondary.messageCount == 0) return primary.copy(context = targetContext)

        val w1 = 1.0 - secondaryWeight
        val w2 = secondaryWeight

        return StyleProfile(
            context = targetContext,
            messageCount = primary.messageCount + secondary.messageCount,
            wordLength = blendLength(primary.wordLength, secondary.wordLength, w1, w2),
            charLength = blendLength(primary.charLength, secondary.charLength, w1, w2),
            sentencesPerMessage = lerp(primary.sentencesPerMessage, secondary.sentencesPerMessage, w1, w2),
            emoji = EmojiHabits(
                messagesWithEmojiRate = lerpRate(primary.emoji.messagesWithEmojiRate, secondary.emoji.messagesWithEmojiRate, w1, w2),
                meanEmojiPerMessage = lerp(primary.emoji.meanEmojiPerMessage, secondary.emoji.meanEmojiPerMessage, w1, w2),
                topEmoji = blendTokens(primary.emoji.topEmoji, secondary.emoji.topEmoji, w1, w2, VoiceStyleAnalyzer.MAX_TOP_EMOJI),
            ),
            punctuation = PunctuationHabits(
                exclamationRate = lerpRate(primary.punctuation.exclamationRate, secondary.punctuation.exclamationRate, w1, w2),
                questionMarkRate = lerpRate(primary.punctuation.questionMarkRate, secondary.punctuation.questionMarkRate, w1, w2),
                ellipsisRate = lerpRate(primary.punctuation.ellipsisRate, secondary.punctuation.ellipsisRate, w1, w2),
                commaRate = lerpRate(primary.punctuation.commaRate, secondary.punctuation.commaRate, w1, w2),
                noEndingPunctuationRate = lerpRate(primary.punctuation.noEndingPunctuationRate, secondary.punctuation.noEndingPunctuationRate, w1, w2),
                endingPeriodRate = lerpRate(primary.punctuation.endingPeriodRate, secondary.punctuation.endingPeriodRate, w1, w2),
            ),
            capitalization = CapitalizationHabits(
                lowercaseStartRate = lerpRate(primary.capitalization.lowercaseStartRate, secondary.capitalization.lowercaseStartRate, w1, w2),
                allCapsWordRate = lerpRate(primary.capitalization.allCapsWordRate, secondary.capitalization.allCapsWordRate, w1, w2),
                messagesWithAllCapsRate = lerpRate(primary.capitalization.messagesWithAllCapsRate, secondary.capitalization.messagesWithAllCapsRate, w1, w2),
            ),
            commonGreetings = blendTokens(primary.commonGreetings, secondary.commonGreetings, w1, w2, VoiceStyleAnalyzer.MAX_TOP_GREETINGS),
            commonSignOffs = blendTokens(primary.commonSignOffs, secondary.commonSignOffs, w1, w2, VoiceStyleAnalyzer.MAX_TOP_SIGN_OFFS),
            abbreviationsAndSlang = blendTokens(primary.abbreviationsAndSlang, secondary.abbreviationsAndSlang, w1, w2, VoiceStyleAnalyzer.MAX_TOP_SLANG),
            slangMessageRate = lerpRate(primary.slangMessageRate, secondary.slangMessageRate, w1, w2),
            questionRate = lerpRate(primary.questionRate, secondary.questionRate, w1, w2),
            laugh = blendLaughs(primary.laugh, secondary.laugh, w1, w2),
            formalityScore = lerpRate(primary.formalityScore, secondary.formalityScore, w1, w2),
        )
    }

    private fun lerp(a: Double, b: Double, w1: Double, w2: Double): Double = w1 * a + w2 * b

    private fun lerpRate(a: Double, b: Double, w1: Double, w2: Double): Double =
        (w1 * a + w2 * b).coerceIn(0.0, 1.0)

    private fun blendLength(a: LengthStats, b: LengthStats, w1: Double, w2: Double): LengthStats =
        LengthStats(
            mean = lerp(a.mean, b.mean, w1, w2),
            q1 = lerp(a.q1, b.q1, w1, w2),
            median = lerp(a.median, b.median, w1, w2),
            q3 = lerp(a.q3, b.q3, w1, w2),
            min = min(a.min, b.min),
            max = max(a.max, b.max),
        )

    private fun blendTokens(
        first: List<TokenFrequency>,
        second: List<TokenFrequency>,
        w1: Double,
        w2: Double,
        limit: Int,
    ): List<TokenFrequency> {
        if (first.isEmpty() && second.isEmpty()) return emptyList()
        val combined = HashMap<String, Double>()
        for (item in first) {
            combined[item.token] = (combined[item.token] ?: 0.0) + w1 * item.messageShare
        }
        for (item in second) {
            combined[item.token] = (combined[item.token] ?: 0.0) + w2 * item.messageShare
        }
        return combined.entries
            .asSequence()
            .filter { it.value > 0.0 && it.key.length <= StyleProfile.MAX_TOKEN_LENGTH }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .take(limit)
            .map { (token, share) -> TokenFrequency(token, share.coerceIn(0.0, 1.0)) }
            .toList()
    }

    private fun blendLaughs(a: LaughHabits, b: LaughHabits, w1: Double, w2: Double): LaughHabits {
        val blendedRate = lerpRate(a.laughMessageRate, b.laughMessageRate, w1, w2)
        if (blendedRate <= 0.0) return LaughHabits.EMPTY

        val weighted = HashMap<LaughStyle, Double>()
        for ((style, share) in a.styleShares) {
            weighted[style] = (weighted[style] ?: 0.0) + w1 * a.laughMessageRate * share
        }
        for ((style, share) in b.styleShares) {
            weighted[style] = (weighted[style] ?: 0.0) + w2 * b.laughMessageRate * share
        }
        val total = weighted.values.sum()
        if (total <= 0.0) return LaughHabits.EMPTY

        val shares = weighted.entries
            .sortedByDescending { it.value }
            .associate { (style, v) -> style to v / total }

        return LaughHabits(
            laughMessageRate = blendedRate,
            primaryStyle = VoiceStyleAnalyzer.pickPrimaryLaughStyle(shares),
            styleShares = shares,
        )
    }
}
