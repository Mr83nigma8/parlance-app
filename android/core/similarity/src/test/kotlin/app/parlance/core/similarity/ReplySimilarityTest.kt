package app.parlance.core.similarity

import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. All examples and names are invented. Each fixture uses a fresh, ephemeral test key. */
class ReplySimilarityTest {
    private val key = KeyGenerator.getInstance("HmacSHA256").generateKey()
    private val engine = ReplySimilarity(key)
    private fun tokens(text: String) = normalize(text).tokens
    private fun match(a: String, b: String) = engine.check(a, listOf(engine.signature(b)))
    private fun drop(a: String, b: String) = engine.dedupe(listOf(a, b)).dropped.single().reason

    @Test fun caseFolds() {
        assertEquals(Repeat.SAME, match("Hey THERE", "hey there"))
    }

    @Test fun whitespaceCollapses() {
        assertEquals(Repeat.SAME, match("\t Hey\n  there\u00a0", "hey there"))
    }

    @Test fun punctuationSeparatesWords() {
        assertEquals(listOf("tea", "or", "coffee"), tokens("Tea—or...coffee?!"))
    }

    @Test fun apostrophesFoldInsideWords() {
        assertEquals(Repeat.SAME, match("I’m in", "I'm in!"))
        assertEquals(listOf("dont"), tokens("don't"))
    }

    @Test fun nfkcNormalizesWidthAndLigatures() {
        assertEquals(Repeat.SAME, match("Ｃｏﬀｅｅ？", "coffee"))
    }

    @Test fun combiningAccentsNormalize() {
        assertEquals(Repeat.SAME, match("Cafe\u0301", "CAFÉ"))
    }

    @Test fun nonLatinTextIsRetained() {
        assertEquals(listOf("こんにちは", "世界"), tokens("こんにちは、世界！"))
    }

    @Test fun placeholderIsOneOpaqueWord() {
        assertEquals(listOf("hi", "[[name]]", "here"), tokens("Hi [[Nori Kite]], here"))
        assertEquals(1, normalize("[[Nori Kite]]").characters.size)
    }

    @Test fun placeholderNamesDoNotChangeMatch() {
        assertEquals(Repeat.SAME, match("[[Nori Kite]], tea?", "[[Vela]], tea!"))
    }

    @Test fun malformedPlaceholderDoesNotSwallowRest() {
        assertEquals(listOf("hi", "there", "again"), tokens("Hi [[there again"))
    }

    @Test fun adjacentEmojiAreSeparateTokens() {
        assertEquals(listOf("hey", "🎈", "🚀", "you"), tokens("Hey🎈🚀you"))
    }

    @Test fun joinedEmojiAndSkinToneStayTogether() {
        assertEquals(listOf("👩🏽‍🚀", "👨‍👨‍👦"), tokens("👩🏽‍🚀👨‍👨‍👦"))
    }

    @Test fun flagsAndKeycapsStayTogether() {
        assertEquals(listOf("🇨🇦", "1⃣"), tokens("🇨🇦1️⃣"))
    }

    @Test fun presentationSelectorDoesNotSplitHeart() {
        assertEquals(Repeat.SAME, match("❤", "❤️"))
    }

    @Test fun emojiChangeOnTextIsFuzzy() {
        assertEquals(Reason.EMOJI_CHANGE, drop("Hi 🐾", "Hi 🌿"))
        assertEquals(Repeat.VERY_SIMILAR, match("Hi 🐾", "Hi 🌿"))
    }

    @Test fun addingEmojiDoesNotCreateAnotherSuggestion() {
        assertEquals(Reason.EMOJI_CHANGE, drop("Good evening!", "Good evening 🤗"))
    }

    @Test fun differentEmojiOnlyMessagesStayDifferent() {
        assertEquals(Repeat.DIFFERENT, match("😎", "🙁"))
        assertEquals(listOf(0, 1), engine.dedupe(listOf("👋", "👍")).kept)
    }

    @Test fun exactEmojiOnlyMatches() {
        assertEquals(Repeat.SAME, match("👋", " 👋!"))
    }

    @Test fun reorderedParaphraseUsesWordOverlap() {
        assertEquals(Reason.WORDS, drop("How about tea tomorrow?", "Tomorrow, how about tea?"))
    }

    @Test fun phraseOverlapHandlesChangedWords() {
        assertEquals(Reason.WORD_PAIRS, drop("Maybe we could get some coffee after the show", "Perhaps we could get some coffee after the movie"))
    }

    @Test fun characterOverlapHandlesSpelling() {
        assertEquals(Reason.CHARACTERS, drop("paddleboarding!", "paddleboardin!"))
    }

    @Test fun changedActivityAloneDoesNotRequireADrop() {
        val choices = listOf("Maybe we could get some coffee", "Perhaps we could get some tea")
        assertEquals(listOf(0, 1), engine.dedupe(choices).kept)
    }

    @Test fun internalSpellingChangeCanFallBackToEditRatio() {
        assertEquals(Reason.EDIT_DISTANCE, drop("paddleboarding!", "paddleboording!"))
    }

    @Test fun shortTypoUsesEditRatio() {
        assertEquals(Reason.EDIT_DISTANCE, drop("camping", "camqing"))
    }

    @Test fun singleInsertionUsesEditRatio() {
        assertEquals(Reason.EDIT_DISTANCE, drop("camping", "campping"))
    }

    @Test fun singleDeletionIsSymmetric() {
        assertEquals(Reason.EDIT_DISTANCE, drop("campping", "camping"))
    }

    @Test fun unrelatedShortWordsSurvive() {
        assertTrue(engine.dedupe(listOf("cat", "car", "cap", "can")).dropped.isEmpty())
    }

    @Test fun differentQuestionsSurvive() {
        assertEquals(Repeat.DIFFERENT, match("What made you laugh today?", "Where do you like hiking?"))
    }

    @Test fun sharedGreetingIsInsufficient() {
        assertEquals(Repeat.DIFFERENT, match("Hey, how was the concert?", "Hey, favorite food downtown?"))
    }

    @Test fun samePunctuationOnlyInputCollapses() {
        assertEquals(listOf(0), engine.dedupe(listOf("!!!", "...", " ")).kept)
    }

    @Test fun keepsFirstAndReportsOriginalIndices() {
        val result = engine.dedupe(listOf("Tea?", "Surfing!", "TEA", "Surfing 😄", "Picnic?"))
        assertEquals(listOf(0, 1, 4), result.kept)
        assertEquals(listOf(Dropped(2, 0, Reason.SAME), Dropped(3, 1, Reason.EMOJI_CHANGE)), result.dropped)
    }

    @Test fun everyDuplicatePointsToFirst() {
        val result = engine.dedupe(List(10) { "Board games?" })
        assertEquals(listOf(0), result.kept)
        assertEquals(9, result.dropped.size)
        assertTrue(result.dropped.all { it.matchedIndex == 0 })
    }

    @Test fun emptyListIsAllowed() {
        assertEquals(Selection(emptyList(), emptyList()), engine.dedupe(emptyList()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun tooManyCandidatesAreRejected() { engine.dedupe(List(11) { "Test" }) }

    @Test fun resultsAreStable() {
        val lines = listOf("Fancy some tea?", "Who is your favorite author?", "Fancy some tea 🍵")
        assertEquals(engine.dedupe(lines), engine.dedupe(lines))
    }

    @Test fun repeatedParaphraseIsVerySimilar() {
        assertEquals(Repeat.VERY_SIMILAR, match("Want to try brunch tomorrow?", "Tomorrow, want to try brunch?"))
    }

    @Test fun exactBeatsNearRegardlessOfOrder() {
        val history = listOf(engine.signature("Brunch? ☕"), engine.signature("Brunch?"))
        assertEquals(Repeat.SAME, engine.check("brunch", history))
        assertEquals(Repeat.SAME, engine.check("brunch", history.reversed()))
    }

    @Test fun historyCanBeEmpty() {
        assertEquals(Repeat.DIFFERENT, engine.check("Picnic?", emptyList()))
    }

    @Test fun blankDraftIsNotARepeat() {
        assertEquals(Repeat.DIFFERENT, match("  ", "Test"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun noSignatureForPunctuationAlone() { engine.signature("?!") }

    @Test fun secondInstanceWithSameKeyRecognizesHistory() {
        val previous = engine.signature("Test opener")
        assertEquals(Repeat.SAME, ReplySimilarity(key).check("Test opener", listOf(previous)))
    }

    @Test fun independentKeysSeparateHistories() {
        val other = ReplySimilarity(KeyGenerator.getInstance("HmacSHA256").generateKey())
        val previous = engine.signature("Test opener")
        assertEquals(Repeat.DIFFERENT, other.check("Test opener", listOf(previous)))
    }

    @Test fun signatureFieldsHaveNoPlainText() {
        val fields = OpenerSignature::class.java.declaredFields.filterNot {
            java.lang.reflect.Modifier.isStatic(it.modifiers)
        }
        assertTrue(fields.all { it.type == ByteArray::class.java || it.type == LongArray::class.java })
    }

    @Test fun debugStringsHideContent() {
        val line = "test-marker [[Vela]]"
        val objects = listOf(engine, normalize(line), engine.signature(line), engine.dedupe(listOf(line, line)))
        for (value in objects) {
            assertFalse(value.toString().contains("marker"))
            assertFalse(value.toString().contains("Vela"))
        }
    }

    @Test fun tighterConfigChangesDecision() {
        val strict = ReplySimilarity(key, SimilarityConfig(edit = 1.0))
        assertEquals(listOf(0, 1), strict.dedupe(listOf("camping", "camqing")).kept)
    }

    @Test fun editDistanceStopsAtConfiguredLength() {
        val strict = ReplySimilarity(key, SimilarityConfig(maxLength = 6))
        assertTrue(strict.dedupe(listOf("camping", "camqing")).dropped.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidThresholdIsRejected() { SimilarityConfig(edit = Double.NaN) }

    @Test(expected = IllegalArgumentException::class)
    fun zeroThresholdIsRejected() { SimilarityConfig(words = 0.0) }

    @Test(expected = IllegalArgumentException::class)
    fun invalidEditWindowIsRejected() { SimilarityConfig(minLength = 10, maxLength = 9) }
}
