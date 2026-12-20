package app.parlance.core.replycheck

import app.parlance.core.voice.StyleProfile
import java.time.Duration
import java.time.Instant

/**
 * Checks a reply draft against recent chat context and an optional [StyleProfile] from
 * `:core:voice`, returning gentle advisory [ReplyTip]s with character spans.
 *
 * Never blocks sending and never rewrites the draft.
 */
object ReplyChecker {

    private val DOUBLE_TEXT_WINDOW: Duration = Duration.ofHours(24)
    private val LONG_GAP_THRESHOLD: Duration = Duration.ofHours(48)

    private val WORD_REGEX = Regex("[\\p{L}\\p{N}]+(?:['’\\-][\\p{L}\\p{N}]+)*")
    private val QUESTION_RUN_REGEX = Regex("\\?+")
    private val PRESSURE_QMARKS_REGEX = Regex("\\?{4,}")
    private val EXCESSIVE_PUNCT_REGEX = Regex("!{3,}|(?=[!?]*!)[!?]{3,}")

    private val PRESSURE_PHRASE_REGEX = Regex(
        "\\b(?:why\\s+(?:aren't|arent|are\\s+not|won't|wont|will\\s+not|didn't|didnt|did\\s+not|haven't|havent|have\\s+not)\\s+(?:you|u)\\s+(?:answering|replying|responding|texting\\s+back|answered|replied|responded|answer|reply|respond|text\\s+back)|why\\s+(?:are|r)\\s+(?:you|u)\\s+ignoring|are\\s+(?:you|u)\\s+(?:ignoring\\s+me|going\\s+to\\s+answer|gonna\\s+answer)|answer\\s+me|reply\\s+to\\s+me|respond\\s+to\\s+me|text\\s+me\\s+back\\s+now|don't\\s+ignore\\s+me|dont\\s+ignore\\s+me|stop\\s+ignoring\\s+me|you\\s+owe\\s+me|u\\s+owe\\s+me|the\\s+least\\s+(?:you|u)\\s+could\\s+do|after\\s+everything\\s+i\\s+did)\\b|\\bhello\\s*[?!]{2,}",
        RegexOption.IGNORE_CASE,
    )

    private val SELF_DEPRECATION_REGEX = Regex(
        "\\b(?:sorry\\s+(?:i'm|im|i\\s+am)\\s+(?:so\\s+)?(?:boring|annoying|awkward|weird|lame|bad\\s+at\\s+this|terrible\\s+at\\s+this|the\\s+worst)|(?:i'm|im|i\\s+am)\\s+(?:so\\s+)?(?:boring|pathetic|a\\s+loser|the\\s+worst|not\\s+good\\s+enough|terrible\\s+at\\s+this|bad\\s+at\\s+texting|really\\s+annoying|so\\s+awkward)|sorry\\s+(?:to\\s+bother|for\\s+bothering)\\s+(?:you|u)|nobody\\s+likes\\s+me|(?:you|u)\\s+probably\\s+(?:hate\\s+me|don't\\s+want\\s+to\\s+talk|regret\\s+matching))\\b",
        RegexOption.IGNORE_CASE,
    )

    private val LOW_EFFORT_OPENERS = setOf(
        "hey", "heyy", "heyyy", "hi", "hii", "hiii", "hello", "yo", "sup", "wyd", "u up", "you up",
    )

    private val STIFF_FORMAL_REGEX = Regex(
        "\\b(?:i\\s+hope\\s+this\\s+(?:message|text)\\s+finds\\s+you\\s+well|please\\s+be\\s+advised|to\\s+whom\\s+it\\s+may\\s+concern|sincerely|kind\\s+regards|best\\s+regards)\\b|^dear\\s+[\\p{L}]+,",
        RegexOption.IGNORE_CASE,
    )

    private val CASUAL_SLANG_REGEX = Regex(
        "\\b(?:u|ur|ngl|wyd|wbu|hbu|frfr|af|bro|dude|lol|lmao|idk|tbh)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val HARMLESS_ACRONYMS = setOf(
        "ASAP", "RSVP", "TGIF", "HVAC", "NASA", "UCLA", "IMHO", "LMAO", "ROFL", "HAHA", "OKAY", "WIFI", "HTML", "HTTP",
    )

    fun check(
        draft: String,
        recentMessages: List<RecentMessage> = emptyList(),
        styleProfile: StyleProfile? = null,
        now: Instant? = null,
    ): List<ReplyTip> {
        val trimmed = draft.trim()
        if (trimmed.isEmpty()) return emptyList()

        val fullSpan = listOf(TextSpan(0, draft.length))
        val draftWords = extractWords(draft)
        val tips = mutableListOf<ReplyTip>()

        // 1. Pressure / coercion (CAUTION) — checked first for prominence.
        val pressureSpans = buildList {
            for (m in PRESSURE_PHRASE_REGEX.findAll(draft)) {
                add(TextSpan(m.range.first, m.range.last + 1))
            }
            for (m in PRESSURE_QMARKS_REGEX.findAll(draft)) {
                add(TextSpan(m.range.first, m.range.last + 1))
            }
        }.sortedBy { it.start }
        if (pressureSpans.isNotEmpty()) {
            tips.add(ReplyTip(ReplyTipKind.PRESSURE, TipSeverity.CAUTION, pressureSpans))
        }

        // 2. Much longer than their recent messages.
        val theirMessages = recentMessages.filter { it.sender == MessageSender.THEM }
        if (theirMessages.size >= 2) {
            val avgThemWords = theirMessages.takeLast(6).map { extractWords(it.text).size }.average()
            if (draftWords.size >= 35 && draftWords.size >= avgThemWords * 3.5 && draftWords.size - avgThemWords >= 25.0) {
                tips.add(ReplyTip(ReplyTipKind.MUCH_LONGER_THAN_THEIRS, TipSeverity.INFO, fullSpan))
            }
        }

        // 3. Several questions at once.
        val qSpans = QUESTION_RUN_REGEX.findAll(draft)
            .map { TextSpan(it.range.first, it.range.last + 1) }
            .toList()
        if (qSpans.size >= 3) {
            tips.add(ReplyTip(ReplyTipKind.MULTIPLE_QUESTIONS, TipSeverity.INFO, qSpans))
        }

        // 4. Double-texting while waiting for a reply.
        val trailingMe = countTrailingMe(recentMessages)
        if (trailingMe > 0) {
            val lastMeTs = recentMessages.lastOrNull { it.sender == MessageSender.ME }?.timestamp
            val withinReplyWindow = now == null || lastMeTs == null ||
                Duration.between(lastMeTs, now) < DOUBLE_TEXT_WINDOW
            if (trailingMe >= 2 || withinReplyWindow) {
                tips.add(ReplyTip(ReplyTipKind.DOUBLE_TEXTING, TipSeverity.INFO, fullSpan))
            }
        }

        // 5. Low-effort "hey" after a long gap.
        val normalizedBare = normalizeBareOpener(trimmed)
        if (normalizedBare in LOW_EFFORT_OPENERS) {
            val lastAnyTs = recentMessages.lastOrNull { it.timestamp != null }?.timestamp
            if (now != null && lastAnyTs != null && Duration.between(lastAnyTs, now) >= LONG_GAP_THRESHOLD) {
                tips.add(ReplyTip(ReplyTipKind.LOW_EFFORT_AFTER_GAP, TipSeverity.INFO, fullSpan))
            }
        }

        // 6. Repeating something already sent recently.
        val recentMe = recentMessages.filter { it.sender == MessageSender.ME }.takeLast(5)
        if (recentMe.any { isNearRepeat(trimmed, draftWords, it.text) }) {
            tips.add(ReplyTip(ReplyTipKind.REPEATED_MESSAGE, TipSeverity.INFO, fullSpan))
        }

        // 7. ALL CAPS words.
        val allCapsSpans = findAllCapsSpans(draft)
        val hasLongCaps = allCapsSpans.any { (it.endExclusive - it.start) >= 5 }
        if (allCapsSpans.size >= 2 || hasLongCaps) {
            tips.add(ReplyTip(ReplyTipKind.ALL_CAPS, TipSeverity.INFO, allCapsSpans))
        }

        // 8. Runs of punctuation (excluding pure ???? already flagged as PRESSURE).
        val punctSpans = EXCESSIVE_PUNCT_REGEX.findAll(draft)
            .map { TextSpan(it.range.first, it.range.last + 1) }
            .toList()
        if (punctSpans.isNotEmpty()) {
            tips.add(ReplyTip(ReplyTipKind.EXCESSIVE_PUNCTUATION, TipSeverity.INFO, punctSpans))
        }

        // 9. Emoji use far from his usual style and theirs.
        val draftEmojis = findEmojiSpans(draft)
        if (draftEmojis.size >= 4) {
            val ownerLowEmoji = styleProfile != null &&
                styleProfile.messageCount >= 5 &&
                styleProfile.emoji.meanEmojiPerMessage <= 0.5
            val theirLowEmoji = theirMessages.size >= 2 &&
                theirMessages.takeLast(6).map { findEmojiSpans(it.text).size }.average() <= 0.5
            val bothLowOrExtreme = (ownerLowEmoji && (theirMessages.size < 2 || theirLowEmoji)) ||
                (theirLowEmoji && styleProfile == null) ||
                (draftEmojis.size >= 6 && (styleProfile == null || styleProfile.emoji.meanEmojiPerMessage <= 1.0))
            if (bothLowOrExtreme) {
                tips.add(ReplyTip(ReplyTipKind.EMOJI_MISMATCH, TipSeverity.INFO, draftEmojis))
            }
        }

        // 10. Self-deprecation.
        val selfDepSpans = SELF_DEPRECATION_REGEX.findAll(draft)
            .map { TextSpan(it.range.first, it.range.last + 1) }
            .toList()
        if (selfDepSpans.isNotEmpty()) {
            tips.add(ReplyTip(ReplyTipKind.SELF_DEPRECATION, TipSeverity.INFO, selfDepSpans))
        }

        // 11. Not sounding like him (when a StyleProfile with enough messages is provided).
        if (styleProfile != null && styleProfile.messageCount >= 5 && mismatchesStyle(trimmed, styleProfile)) {
            tips.add(ReplyTip(ReplyTipKind.NOT_SOUNDING_LIKE_YOU, TipSeverity.INFO, fullSpan))
        }

        return tips
    }

    private fun extractWords(text: String): List<String> =
        WORD_REGEX.findAll(text).map { it.value }.toList()

    private fun countTrailingMe(messages: List<RecentMessage>): Int {
        var count = 0
        for (i in messages.lastIndex downTo 0) {
            if (messages[i].sender == MessageSender.ME) count++ else break
        }
        return count
    }

    private fun normalizeBareOpener(text: String): String =
        text.lowercase()
            .replace(Regex("[^a-z\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun isNearRepeat(draftTrimmed: String, draftWords: List<String>, previous: String): Boolean {
        val normDraft = draftTrimmed.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), "").replace(Regex("\\s+"), " ").trim()
        val normPrev = previous.trim().lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), "").replace(Regex("\\s+"), " ").trim()
        if (normDraft.length >= 4 && normDraft == normPrev) return true

        val prevWords = extractWords(previous)
        if (draftWords.size >= 3 && prevWords.size >= 3) {
            val a = draftWords.map { it.lowercase() }.toSet()
            val b = prevWords.map { it.lowercase() }.toSet()
            val union = (a union b).size
            if (union > 0 && (a intersect b).size.toDouble() / union >= 0.80) return true
        }
        return false
    }

    private fun findAllCapsSpans(text: String): List<TextSpan> = buildList {
        for (match in WORD_REGEX.findAll(text)) {
            val value = match.value
            val letters = value.filter { it.isLetter() }
            if (letters.length >= 3 && letters.all { it.isUpperCase() } && value.uppercase() !in HARMLESS_ACRONYMS) {
                add(TextSpan(match.range.first, match.range.last + 1))
            }
        }
    }

    private fun mismatchesStyle(trimmed: String, profile: StyleProfile): Boolean {
        val firstLetter = trimmed.firstOrNull { it.isLetter() } ?: return false
        val endsSinglePeriod = trimmed.endsWith(".") && !trimmed.endsWith("..")
        val startsUpper = firstLetter.isUpperCase()
        val startsLower = firstLetter.isLowerCase()

        val ownerUsuallyCasualLowercase = profile.capitalization.lowercaseStartRate >= 0.70 &&
            profile.punctuation.endingPeriodRate <= 0.15 &&
            profile.formalityScore <= 0.45

        if (ownerUsuallyCasualLowercase) {
            if (STIFF_FORMAL_REGEX.containsMatchIn(trimmed)) return true
            if (startsUpper && endsSinglePeriod) return true
        }

        val ownerUsuallyFormal = profile.formalityScore >= 0.75 &&
            profile.capitalization.lowercaseStartRate <= 0.15 &&
            profile.slangMessageRate <= 0.10

        if (ownerUsuallyFormal) {
            val noEndPunct = trimmed.last() !in setOf('.', '!', '?', '…')
            if (startsLower && noEndPunct && CASUAL_SLANG_REGEX.containsMatchIn(trimmed)) return true
        }

        return false
    }

    private fun findEmojiSpans(text: String): List<TextSpan> {
        val spans = mutableListOf<TextSpan>()
        var i = 0
        val len = text.length
        while (i < len) {
            val cp = Character.codePointAt(text, i)
            val cpLen = Character.charCount(cp)
            if (isEmojiCodePoint(cp)) {
                var end = i + cpLen
                while (end < len) {
                    val next = Character.codePointAt(text, end)
                    if (next == 0xFE0F || next in 0x1F3FB..0x1F3FF) {
                        end += Character.charCount(next)
                    } else if (next == 0x200D && end + Character.charCount(next) < len) {
                        val after = end + Character.charCount(next)
                        val joined = Character.codePointAt(text, after)
                        if (isEmojiCodePoint(joined)) {
                            end = after + Character.charCount(joined)
                        } else {
                            break
                        }
                    } else {
                        break
                    }
                }
                spans.add(TextSpan(i, end))
                i = end
            } else {
                i += cpLen
            }
        }
        return spans
    }

    private fun isEmojiCodePoint(cp: Int): Boolean = when (cp) {
        in 0x1F300..0x1FAFF,
        in 0x2600..0x27BF,
        in 0x1F1E6..0x1F1FF -> true
        else -> false
    }
}
