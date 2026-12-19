package app.parlance.core.voice

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * Analyzes the owner's own messages on-device to build a privacy-preserving [StyleProfile].
 * Never retains raw message text; only aggregate statistics and recurring short tokens
 * (<= 12 chars appearing in >= 3 distinct messages) survive.
 */
object VoiceStyleAnalyzer {
    internal const val MAX_TOP_EMOJI = 8
    internal const val MAX_TOP_GREETINGS = 5
    internal const val MAX_TOP_SIGN_OFFS = 5
    internal const val MAX_TOP_SLANG = 10

    private const val DOMINANT_LAUGH_SHARE = 0.55
    private const val DOMINANT_LAUGH_MARGIN = 0.20

    fun analyze(
        messages: List<String>,
        context: String = StyleProfile.DEFAULT_CONTEXT,
    ): StyleProfile {
        require(context.isNotBlank()) { "Context label must not be blank." }
        val normalizedContext = context.trim()
        val nonBlank = messages.map { it.trim() }.filter { it.isNotEmpty() }
        if (nonBlank.isEmpty()) return StyleProfile.empty(normalizedContext)

        val count = nonBlank.size
        val wordCounts = IntArray(count)
        val charCounts = IntArray(count)

        var totalSentences = 0
        var messagesWithEmoji = 0
        var totalEmojis = 0

        var exclamationMsgs = 0
        var questionMarkMsgs = 0
        var ellipsisMsgs = 0
        var commaMsgs = 0
        var noEndingPunctMsgs = 0
        var endingPeriodMsgs = 0

        var letterStartMsgs = 0
        var lowercaseStartMsgs = 0
        var eligibleCapsWords = 0
        var allCapsWords = 0
        var messagesWithAllCaps = 0

        var slangMsgs = 0
        var questionMsgs = 0
        var laughMsgs = 0

        val emojiDocCounts = HashMap<String, Int>()
        val greetingDocCounts = HashMap<String, Int>()
        val signOffDocCounts = HashMap<String, Int>()
        val slangDocCounts = HashMap<String, Int>()
        val laughStyleCounts = HashMap<LaughStyle, Int>()

        for (i in 0 until count) {
            val msg = nonBlank[i]
            charCounts[i] = msg.codePointCount(0, msg.length)

            val words = VoiceLexicon.extractWords(msg)
            wordCounts[i] = words.size
            totalSentences += VoiceLexicon.countSentences(msg)

            val emojis = VoiceLexicon.extractEmojis(msg)
            var hasLaugh = false
            if (emojis.isNotEmpty()) {
                messagesWithEmoji++
                totalEmojis += emojis.size
                val distinctEmojis = HashSet<String>(emojis.size)
                for (emoji in emojis) {
                    distinctEmojis.add(emoji)
                    if (VoiceLexicon.isLaughEmoji(emoji)) {
                        laughStyleCounts[LaughStyle.EMOJI] = (laughStyleCounts[LaughStyle.EMOJI] ?: 0) + 1
                        hasLaugh = true
                    }
                }
                for (emoji in distinctEmojis) {
                    emojiDocCounts[emoji] = (emojiDocCounts[emoji] ?: 0) + 1
                }
            }

            if ('!' in msg) exclamationMsgs++
            if ('?' in msg) questionMarkMsgs++
            if (VoiceLexicon.hasEllipsis(msg)) ellipsisMsgs++
            if (',' in msg) commaMsgs++
            val (noEndPunct, endsPeriod) = VoiceLexicon.classifyEndingPunctuation(msg)
            if (noEndPunct) noEndingPunctMsgs++
            if (endsPeriod) endingPeriodMsgs++

            val firstLetter = msg.firstOrNull { it.isLetter() }
            if (firstLetter != null) {
                letterStartMsgs++
                if (firstLetter.isLowerCase()) lowercaseStartMsgs++
            }

            var msgHasAllCaps = false
            val slangInMsg = HashSet<String>()
            for (word in words) {
                var letterCount = 0
                var allUpper = true
                for (ch in word) {
                    if (ch.isLetter()) {
                        letterCount++
                        if (!ch.isUpperCase()) allUpper = false
                    }
                }
                if (letterCount >= 2) {
                    eligibleCapsWords++
                    if (allUpper) {
                        allCapsWords++
                        msgHasAllCaps = true
                    }
                }

                val slang = VoiceLexicon.normalizeSlangToken(word)
                if (slang != null) slangInMsg.add(slang)

                val laughStyle = VoiceLexicon.classifyLaughWord(word)
                if (laughStyle != null) {
                    laughStyleCounts[laughStyle] = (laughStyleCounts[laughStyle] ?: 0) + 1
                    hasLaugh = true
                }
            }
            if (msgHasAllCaps) messagesWithAllCaps++

            if (slangInMsg.isNotEmpty()) {
                slangMsgs++
                for (token in slangInMsg) {
                    slangDocCounts[token] = (slangDocCounts[token] ?: 0) + 1
                }
            }
            if (hasLaugh) laughMsgs++

            VoiceLexicon.detectGreeting(words)?.let { greeting ->
                greetingDocCounts[greeting] = (greetingDocCounts[greeting] ?: 0) + 1
            }
            VoiceLexicon.detectSignOff(words)?.let { signOff ->
                signOffDocCounts[signOff] = (signOffDocCounts[signOff] ?: 0) + 1
            }
            if (VoiceLexicon.isQuestion(msg, words)) questionMsgs++
        }

        val invCount = 1.0 / count
        val wordLength = computeLengthStats(wordCounts)
        val charLength = computeLengthStats(charCounts)
        val sentencesPerMessage = totalSentences * invCount

        val emojiHabits = EmojiHabits(
            messagesWithEmojiRate = messagesWithEmoji * invCount,
            meanEmojiPerMessage = totalEmojis * invCount,
            topEmoji = rankTokens(emojiDocCounts, count, MAX_TOP_EMOJI),
        )

        val punctuation = PunctuationHabits(
            exclamationRate = exclamationMsgs * invCount,
            questionMarkRate = questionMarkMsgs * invCount,
            ellipsisRate = ellipsisMsgs * invCount,
            commaRate = commaMsgs * invCount,
            noEndingPunctuationRate = noEndingPunctMsgs * invCount,
            endingPeriodRate = endingPeriodMsgs * invCount,
        )

        val capitalization = CapitalizationHabits(
            lowercaseStartRate = if (letterStartMsgs > 0) lowercaseStartMsgs.toDouble() / letterStartMsgs else 0.0,
            allCapsWordRate = if (eligibleCapsWords > 0) allCapsWords.toDouble() / eligibleCapsWords else 0.0,
            messagesWithAllCapsRate = messagesWithAllCaps * invCount,
        )

        val commonGreetings = rankTokens(greetingDocCounts, count, MAX_TOP_GREETINGS)
        val commonSignOffs = rankTokens(signOffDocCounts, count, MAX_TOP_SIGN_OFFS)
        val slangTokens = rankTokens(slangDocCounts, count, MAX_TOP_SLANG)
        val slangRate = slangMsgs * invCount
        val questionRate = questionMsgs * invCount
        val laughHabits = summarizeLaughs(laughMsgs * invCount, laughStyleCounts)

        val formality = computeFormality(
            wordMedian = wordLength.median,
            punctuation = punctuation,
            capitalization = capitalization,
            slangMessageRate = slangRate,
            emojiRate = emojiHabits.messagesWithEmojiRate,
        )

        return StyleProfile(
            context = normalizedContext,
            messageCount = count,
            wordLength = wordLength,
            charLength = charLength,
            sentencesPerMessage = sentencesPerMessage,
            emoji = emojiHabits,
            punctuation = punctuation,
            capitalization = capitalization,
            commonGreetings = commonGreetings,
            commonSignOffs = commonSignOffs,
            abbreviationsAndSlang = slangTokens,
            slangMessageRate = slangRate,
            questionRate = questionRate,
            laugh = laughHabits,
            formalityScore = formality,
        )
    }

    /**
     * Groups [messages] by normalized (trimmed, lowercase) context label and analyzes each context
     * independently.
     */
    fun analyzeByContext(messages: List<ContextMessage>): Map<String, StyleProfile> {
        if (messages.isEmpty()) return emptyMap()
        val grouped = LinkedHashMap<String, MutableList<String>>()
        for (message in messages) {
            val key = message.context.trim().lowercase()
            grouped.getOrPut(key) { mutableListOf() }.add(message.text)
        }
        return grouped.mapValues { (context, texts) -> analyze(texts, context) }
    }

    /**
     * Analyzes each context entry in [messagesByContext] independently under its normalized
     * (trimmed, lowercase) context label.
     */
    fun analyzeByContext(messagesByContext: Map<String, List<String>>): Map<String, StyleProfile> {
        if (messagesByContext.isEmpty()) return emptyMap()
        val merged = LinkedHashMap<String, MutableList<String>>()
        for ((context, texts) in messagesByContext) {
            require(context.isNotBlank()) { "Context label must not be blank." }
            val key = context.trim().lowercase()
            merged.getOrPut(key) { mutableListOf() }.addAll(texts)
        }
        return merged.mapValues { (context, texts) -> analyze(texts, context) }
    }

    private fun computeLengthStats(values: IntArray): LengthStats {
        values.sort()
        val sum = values.fold(0L) { acc, v -> acc + v }
        return LengthStats(
            mean = sum.toDouble() / values.size,
            q1 = percentile(values, 0.25),
            median = percentile(values, 0.50),
            q3 = percentile(values, 0.75),
            min = values.first(),
            max = values.last(),
        )
    }

    private fun percentile(sorted: IntArray, p: Double): Double {
        if (sorted.size == 1) return sorted[0].toDouble()
        val pos = p * (sorted.size - 1)
        val lo = floor(pos).toInt()
        val hi = ceil(pos).toInt()
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
    }

    private fun rankTokens(
        docCounts: Map<String, Int>,
        messageCount: Int,
        limit: Int,
    ): List<TokenFrequency> = docCounts.entries
        .asSequence()
        .filter { (token, count) ->
            token.length <= StyleProfile.MAX_TOKEN_LENGTH &&
                count >= StyleProfile.MIN_TOKEN_MESSAGES
        }
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(limit)
        .map { (token, count) ->
            TokenFrequency(
                token = token,
                messageShare = (count.toDouble() / messageCount).coerceIn(0.0, 1.0),
            )
        }
        .toList()

    private fun summarizeLaughs(
        laughMessageRate: Double,
        styleCounts: Map<LaughStyle, Int>,
    ): LaughHabits {
        val total = styleCounts.values.sum()
        if (total == 0 || laughMessageRate <= 0.0) return LaughHabits.EMPTY

        val shares = styleCounts.entries
            .sortedByDescending { it.value }
            .associate { (style, count) -> style to count.toDouble() / total }

        return LaughHabits(
            laughMessageRate = laughMessageRate.coerceIn(0.0, 1.0),
            primaryStyle = pickPrimaryLaughStyle(shares),
            styleShares = shares,
        )
    }

    internal fun pickPrimaryLaughStyle(shares: Map<LaughStyle, Double>): LaughStyle {
        if (shares.isEmpty()) return LaughStyle.NONE
        val sorted = shares.entries.sortedWith(
            compareByDescending<Map.Entry<LaughStyle, Double>> { it.value }.thenBy { it.key.ordinal },
        )
        val top = sorted[0]
        if (sorted.size == 1) return top.key
        val runnerUp = sorted[1]
        return if (top.value >= DOMINANT_LAUGH_SHARE || top.value - runnerUp.value >= DOMINANT_LAUGH_MARGIN) {
            top.key
        } else {
            LaughStyle.MIXED
        }
    }

    private fun computeFormality(
        wordMedian: Double,
        punctuation: PunctuationHabits,
        capitalization: CapitalizationHabits,
        slangMessageRate: Double,
        emojiRate: Double,
    ): Double {
        val capFactor = (
            (1.0 - capitalization.lowercaseStartRate) * 0.8 +
                (1.0 - min(1.0, capitalization.messagesWithAllCapsRate * 2.0)) * 0.2
            ).coerceIn(0.0, 1.0)
        val punctFactor = (
            (1.0 - punctuation.noEndingPunctuationRate) * 0.65 +
                min(1.0, punctuation.commaRate * 2.0) * 0.35
            ).coerceIn(0.0, 1.0)
        val noSlangFactor = (1.0 - min(1.0, slangMessageRate * 1.25)).coerceIn(0.0, 1.0)
        val lowEmojiFactor = (1.0 - min(1.0, emojiRate * 1.25)).coerceIn(0.0, 1.0)
        val lengthFactor = ((wordMedian - 3.0) / 14.0).coerceIn(0.0, 1.0)

        return (
            0.25 * capFactor +
                0.25 * punctFactor +
                0.25 * noSlangFactor +
                0.10 * lowEmojiFactor +
                0.15 * lengthFactor
            ).coerceIn(0.0, 1.0)
    }
}
