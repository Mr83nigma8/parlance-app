package app.parlance.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every message, name, place, code and context below is completely invented.
 */
class VoiceStyleAnalyzerTest {

    // ---- 1. Empty, blank & validation ----

    @Test
    fun emptyInputReturnsEmptyProfileAndBlankGuidance() {
        val profile = VoiceStyleAnalyzer.analyze(emptyList())
        assertEquals(0, profile.messageCount)
        assertEquals(LengthStats.EMPTY, profile.wordLength)
        assertEquals(LengthStats.EMPTY, profile.charLength)
        assertEquals(0.0, profile.sentencesPerMessage, 1e-9)
        assertEquals(LaughStyle.NONE, profile.laugh.primaryStyle)
        assertEquals("", profile.toPromptGuidance())
    }

    @Test
    fun blankAndWhitespaceMessagesAreIgnored() {
        val profile = VoiceStyleAnalyzer.analyze(listOf("", "   ", "\n\t", "hey there"))
        assertEquals(1, profile.messageCount)
        assertEquals(2.0, profile.wordLength.mean, 1e-9)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankContextInAnalyze() {
        VoiceStyleAnalyzer.analyze(listOf("hi"), context = "   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankContextInContextMessage() {
        ContextMessage(" ", "hello")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlendWeightAboveOne() {
        val a = VoiceStyleAnalyzer.analyze(listOf("hey"))
        val b = VoiceStyleAnalyzer.analyze(listOf("hello"))
        a.blendWith(b, otherWeight = 1.2)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlendWeightBelowZero() {
        val a = VoiceStyleAnalyzer.analyze(listOf("hey"))
        val b = VoiceStyleAnalyzer.analyze(listOf("hello"))
        a.blendWith(b, otherWeight = -0.1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTokenLongerThan12Characters() {
        TokenFrequency("thirteenchars", 0.5)
    }

    // ---- 2. Length distributions & quartiles ----

    @Test
    fun wordLengthComputesMeanMinMaxAndQuartiles() {
        val messages = listOf(
            "hi",                                // 1 word
            "sounds good",                       // 2 words
            "see you soon",                      // 3 words
            "heading over there now",            // 4 words
            "just parked near the corner",       // 5 words
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(3.0, profile.wordLength.mean, 1e-6)
        assertEquals(2.0, profile.wordLength.q1, 1e-6)
        assertEquals(3.0, profile.wordLength.median, 1e-6)
        assertEquals(4.0, profile.wordLength.q3, 1e-6)
        assertEquals(1, profile.wordLength.min)
        assertEquals(5, profile.wordLength.max)
    }

    @Test
    fun charLengthCountsCodePointsAndComputesQuartiles() {
        val messages = listOf(
            "ab",        // 2 code points
            "abcd",      // 4 code points
            "abcdef",    // 6 code points
            "abcdefg😉", // 8 code points (emoji = 1 code point, not 2 UTF-16 units)
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(5.0, profile.charLength.mean, 1e-6)
        assertEquals(3.5, profile.charLength.q1, 1e-6)
        assertEquals(5.0, profile.charLength.median, 1e-6)
        assertEquals(6.5, profile.charLength.q3, 1e-6)
        assertEquals(2, profile.charLength.min)
        assertEquals(8, profile.charLength.max)
    }

    @Test
    fun singleMessageQuartilesCollapseToSameValue() {
        val profile = VoiceStyleAnalyzer.analyze(listOf("three word note"))
        assertEquals(3.0, profile.wordLength.q1, 1e-9)
        assertEquals(3.0, profile.wordLength.median, 1e-9)
        assertEquals(3.0, profile.wordLength.q3, 1e-9)
        assertEquals(3, profile.wordLength.min)
        assertEquals(3, profile.wordLength.max)
    }

    // ---- 3. Sentences per message ----

    @Test
    fun unpunctuatedSingleSentenceCountsAsOne() {
        val profile = VoiceStyleAnalyzer.analyze(listOf("on my way now", "grabbing tea first"))
        assertEquals(1.0, profile.sentencesPerMessage, 1e-6)
    }

    @Test
    fun multiSentenceMessagesCountTerminalRunsOnce() {
        val messages = listOf(
            "Sounds great! See you at 7.",            // 2 sentences
            "Wait... are you serious?! No way!!",     // 3 sentences
            "Just got home.",                         // 1 sentence
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(2.0, profile.sentencesPerMessage, 1e-6)
    }

    @Test
    fun abbreviationsAndDecimalsDoNotSplitSentences() {
        val messages = listOf(
            "Meet Dr. Fern 3.5 miles past Maple St. tonight.",
            "Mr. Bramble said 2.5 hours is plenty.",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(1.0, profile.sentencesPerMessage, 1e-6)
    }

    @Test
    fun multilineMessagesCountSeparateNonEmptyLines() {
        val profile = VoiceStyleAnalyzer.analyze(listOf("just landed\nheading to baggage claim\ntext you outside"))
        assertEquals(3.0, profile.sentencesPerMessage, 1e-6)
    }

    // ---- 4. Emoji habits ----

    @Test
    fun emojiRatesAndTopEmojiRankByDistinctMessageShare() {
        val messages = listOf(
            "sounds good 😉",
            "on my way 😉 😂",
            "see you soon 😉 😂",
            "almost there 😉 😂",
            "just plain text",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.8, profile.emoji.messagesWithEmojiRate, 1e-6)
        assertEquals(7.0 / 5.0, profile.emoji.meanEmojiPerMessage, 1e-6)
        assertEquals(listOf("😉", "😂"), profile.emoji.topEmoji.map { it.token })
        assertEquals(0.8, profile.emoji.topEmoji[0].messageShare, 1e-6)
        assertEquals(0.6, profile.emoji.topEmoji[1].messageShare, 1e-6)
    }

    @Test
    fun rareEmojiBelowThreeDistinctMessagesAreExcluded() {
        val messages = listOf(
            "party time 🎉🎉🎉🎉🎉", // 5 times, but only 1 distinct message
            "fun night 🎉",          // 2 distinct messages total -> still excluded
            "good morning",
            "see you later",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.5, profile.emoji.messagesWithEmojiRate, 1e-6)
        assertTrue("Emoji in < 3 messages must be excluded", profile.emoji.topEmoji.isEmpty())
    }

    @Test
    fun handlesCompoundEmojiVariationSelectorsFlagsAndSkinTones() {
        val messages = listOf(
            "love it ❤️ 👋🏽 🇺🇸",
            "thanks ❤️ 👋🏽 🇺🇸",
            "great ❤️ 👋🏽 🇺🇸",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        val top = profile.emoji.topEmoji.map { it.token }.toSet()
        assertTrue("Expected ❤️ in $top", "❤️" in top)
        assertTrue("Expected 👋🏽 in $top", "👋🏽" in top)
        assertTrue("Expected 🇺🇸 in $top", "🇺🇸" in top)
        assertEquals(3.0, profile.emoji.meanEmojiPerMessage, 1e-6)
    }

    @Test
    fun textPresentationSelectorIsNotCountedAsEmoji() {
        val profile = VoiceStyleAnalyzer.analyze(listOf("plain symbol \u2764\uFE0E", "another \u2764\uFE0E", "third \u2764\uFE0E"))
        assertEquals(0.0, profile.emoji.messagesWithEmojiRate, 1e-9)
        assertTrue(profile.emoji.topEmoji.isEmpty())
    }

    // ---- 5. Punctuation habits ----

    @Test
    fun exclamationAndQuestionMarkRatesMeasuredAccurately() {
        val messages = listOf(
            "That sounds awesome!",
            "Are you free Friday?",
            "Wait really?!",
            "Just checking in",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.5, profile.punctuation.exclamationRate, 1e-6)
        assertEquals(0.5, profile.punctuation.questionMarkRate, 1e-6)
    }

    @Test
    fun ellipsisDetectsThreeDotsAndUnicodeEllipsisWithoutCountingAsEndingPeriod() {
        val messages = listOf(
            "thinking about it...",
            "hmm…",
            "sounds good.",
            "ok then",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.5, profile.punctuation.ellipsisRate, 1e-6)
        assertEquals(0.25, profile.punctuation.endingPeriodRate, 1e-6)
        assertEquals(0.25, profile.punctuation.noEndingPunctuationRate, 1e-6)
    }

    @Test
    fun commaRateMeasuresMessagesContainingCommas() {
        val messages = listOf(
            "Hey, let's grab lunch, maybe around noon",
            "Actually, Friday works better",
            "No commas here",
            "None here either",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.5, profile.punctuation.commaRate, 1e-6)
    }

    @Test
    fun endingPunctuationIgnoresTrailingEmojiAndQuotes() {
        val messages = listOf(
            "sounds good 😉",       // no ending punctuation
            "sounds good! 😉",      // ends with !
            "Sounds good. 😉",      // ends with single period
            "\"ready now\"",        // no ending punctuation
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.5, profile.punctuation.noEndingPunctuationRate, 1e-6)
        assertEquals(0.25, profile.punctuation.endingPeriodRate, 1e-6)
    }

    // ---- 6. Capitalization habits ----

    @Test
    fun lowercaseStartRateIgnoresLeadingSymbolsAndEmojiOnlyMessages() {
        val messages = listOf(
            "hey how is it going",
            "😉 sounds fun",
            "\"sure thing\"",
            "Sounds great!",
            "😂😂😂", // no letters -> excluded from letter-start denominator
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.75, profile.capitalization.lowercaseStartRate, 1e-6)
    }

    @Test
    fun allCapsRatesCountMultiLetterCapsOnly() {
        val messages = listOf(
            "OMG YES that was wild", // 2 ALL CAPS out of 5 multi-letter words
            "WAIT really",           // 1 ALL CAPS out of 2 multi-letter words
            "just normal words",     // 0 ALL CAPS out of 3 multi-letter words
            "calm day ahead",        // 0 ALL CAPS out of 3 multi-letter words
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.5, profile.capitalization.messagesWithAllCapsRate, 1e-6)
        assertEquals(3.0 / 13.0, profile.capitalization.allCapsWordRate, 1e-6)
    }

    @Test
    fun singleLetterPronounsAreNotCountedAsAllCaps() {
        val messages = listOf(
            "I had a great time today.",
            "A quick update: I am five minutes away.",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.0, profile.capitalization.allCapsWordRate, 1e-9)
        assertEquals(0.0, profile.capitalization.messagesWithAllCapsRate, 1e-9)
    }

    // ---- 7. Greetings & sign-offs ----

    @Test
    fun detectsRecurringSingleAndMultiWordGreetingsAtStart() {
        val messages = listOf(
            "hey want to grab coffee",
            "Hey! Running five minutes late",
            "hey how was your morning",
            "Good morning, hope you slept well.",
            "good morning! ready for today",
            "Good morning everyone",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        val greetings = profile.commonGreetings.map { it.token }
        assertEquals(listOf("good morning", "hey"), greetings)
        assertEquals(0.5, profile.commonGreetings[0].messageShare, 1e-6)
    }

    @Test
    fun greetingWordsInsideSentenceAreNotCountedAsGreetings() {
        val messages = listOf(
            "I shouted hey across the park",
            "she said hello to the barista",
            "they waved and yelled hey again",
            "everyone said hey when we arrived",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertTrue(profile.commonGreetings.isEmpty())
    }

    @Test
    fun detectsRecurringSingleAndMultiWordSignOffsAtEnd() {
        val messages = listOf(
            "heading to bed now, talk soon!",
            "was great catching up, talk soon",
            "let me know tomorrow, talk soon.",
            "gotta run, later!",
            "catch the train, later 😉",
            "heading in now, later",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        val signOffs = profile.commonSignOffs.map { it.token }
        assertEquals(listOf("later", "talk soon"), signOffs)
    }

    @Test
    fun rareGreetingsAndSignOffsBelowThreeMessagesAreOmitted() {
        val messages = listOf(
            "howdy friend, cheers!",
            "howdy again, cheers!",
            "just checking in on Friday",
            "grabbing dinner now",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertTrue(profile.commonGreetings.isEmpty())
        assertTrue(profile.commonSignOffs.isEmpty())
    }

    // ---- 8. Abbreviations & slang ----

    @Test
    fun detectsRecurringAbbreviationsAndSlang() {
        val messages = listOf(
            "ngl u should totally try that place haha",
            "haha ngl I thought u were joking",
            "u free later? ngl I could use coffee haha",
            "lol same here",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        val tokens = profile.abbreviationsAndSlang.map { it.token }
        assertTrue("'haha' expected in $tokens", "haha" in tokens)
        assertTrue("'ngl' expected in $tokens", "ngl" in tokens)
        assertTrue("'u' expected in $tokens", "u" in tokens)
        assertFalse("'lol' appeared only once and must be excluded", "lol" in tokens)
        assertEquals(1.0, profile.slangMessageRate, 1e-6)
    }

    @Test
    fun slangRepeatedManyTimesInOnlyTwoMessagesIsExcluded() {
        val messages = listOf(
            "lol lol lol lol lol",
            "lol lol again",
            "normal plain sentence",
            "another normal sentence",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertTrue(profile.abbreviationsAndSlang.isEmpty())
        assertEquals(0.5, profile.slangMessageRate, 1e-6)
    }

    // ---- 9. Question rate ----

    @Test
    fun questionRateDetectsExplicitQuestionMarks() {
        val messages = listOf(
            "Free Friday?",
            "What time works?",
            "Sounds good!",
            "On my way",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.5, profile.questionRate, 1e-6)
    }

    @Test
    fun questionRateDetectsImplicitTextingQuestionsWithoutQuestionMark() {
        val messages = listOf(
            "wyd tonight",
            "hey how are you doing",
            "are you free around seven",
            "what time does the movie start",
            "just parked outside",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.8, profile.questionRate, 1e-6)
    }

    @Test
    fun questionRateDoesNotFlagDeclarativeStatements() {
        val messages = listOf(
            "what a great evening that was",
            "I know where you went earlier",
            "how nice of them to save us seats",
            "when the rain stops I will head out",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.0, profile.questionRate, 1e-9)
    }

    // ---- 10. Laugh styles ----

    @Test
    fun laughStyleDetectsHahaDominantIncludingStretchedForms() {
        val messages = listOf("haha nice", "hahahaha no way", "ahaha true", "see you soon")
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.75, profile.laugh.laughMessageRate, 1e-6)
        assertEquals(LaughStyle.HAHA, profile.laugh.primaryStyle)
    }

    @Test
    fun laughStyleDetectsLolDominant() {
        val messages = listOf("lol fair enough", "loool wait what", "lol ok", "normal message")
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.75, profile.laugh.laughMessageRate, 1e-6)
        assertEquals(LaughStyle.LOL, profile.laugh.primaryStyle)
    }

    @Test
    fun laughStyleDetectsLmaoAndRoflDominant() {
        val messages = listOf("lmao no chance", "lmfao I can't", "rofl classic")
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(1.0, profile.laugh.laughMessageRate, 1e-6)
        assertEquals(LaughStyle.LMAO, profile.laugh.primaryStyle)
    }

    @Test
    fun laughStyleDetectsHeheDominant() {
        val messages = listOf("hehe sneaky", "hehehe maybe", "hehe okay")
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(LaughStyle.HEHE, profile.laugh.primaryStyle)
    }

    @Test
    fun laughStyleDetectsEmojiDominant() {
        val messages = listOf("that cat jumped 😂", "no way 🤣", "classic 😂", "see you at 8")
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(0.75, profile.laugh.laughMessageRate, 1e-6)
        assertEquals(LaughStyle.EMOJI, profile.laugh.primaryStyle)
    }

    @Test
    fun laughStyleDetectsMixedWhenBalanced() {
        val messages = listOf("haha nice", "lol fair", "that's wild 😂", "haha true", "lol same", "classic 🤣")
        val profile = VoiceStyleAnalyzer.analyze(messages)
        assertEquals(1.0, profile.laugh.laughMessageRate, 1e-6)
        assertEquals(LaughStyle.MIXED, profile.laugh.primaryStyle)
        assertEquals(3, profile.laugh.styleShares.size)
    }

    @Test
    fun laughStyleIsNoneWhenNoLaughsAppear() {
        val profile = VoiceStyleAnalyzer.analyze(listOf("On my way.", "See you at six.", "Grabbed two coffees."))
        assertEquals(0.0, profile.laugh.laughMessageRate, 1e-9)
        assertEquals(LaughStyle.NONE, profile.laugh.primaryStyle)
        assertTrue(profile.laugh.styleShares.isEmpty())
    }

    // ---- 11. Formality score ----

    @Test
    fun formalityScoreSeparatesCasualConversationalAndFormalStyles() {
        val casual = VoiceStyleAnalyzer.analyze(
            listOf(
                "hey u around rn",
                "haha ngl that was wild 😂",
                "wyd later",
                "lol bet omw",
                "nah idk tbh",
            ),
        )
        val conversational = VoiceStyleAnalyzer.analyze(
            listOf(
                "Hey! How was your week so far?",
                "Sounds great, I can meet near the park at 7.",
                "Let me know if Friday evening works for you!",
                "Looking forward to catching up soon.",
            ),
        )
        val formal = VoiceStyleAnalyzer.analyze(
            listOf(
                "Good morning. Thank you for sending over the details for Thursday, and please let me know if the afternoon time still works for your schedule.",
                "Hello, I appreciate the quick update regarding our plans. I will review the itinerary carefully and follow up with you this evening.",
                "Good afternoon. Please confirm whether seven o'clock remains convenient, as I would like to reserve a quiet table near the courtyard.",
            ),
        )

        assertTrue("Casual formality (${casual.formalityScore}) should be < 0.30", casual.formalityScore < 0.30)
        assertTrue("Formal formality (${formal.formalityScore}) should be > 0.80", formal.formalityScore > 0.80)
        assertTrue(
            "Expected casual (${casual.formalityScore}) < conversational (${conversational.formalityScore}) < formal (${formal.formalityScore})",
            casual.formalityScore < conversational.formalityScore && conversational.formalityScore < formal.formalityScore,
        )
    }

    // ---- 12. Prompt guidance ----

    @Test
    fun promptGuidanceDescribesShortLowercaseCasualStyle() {
        val messages = listOf(
            "haha sounds good 😉",
            "haha yeah maybe 😉",
            "haha on my way 😉",
            "wait really 😉",
            "see u soon",
        )
        val guidance = VoiceStyleAnalyzer.analyze(messages).toPromptGuidance()
        assertTrue("Expected short/lowercase in: $guidance", guidance.contains("short") && guidance.contains("lowercase"))
        assertTrue("Expected 'haha' in: $guidance", guidance.contains("'haha'"))
        assertTrue("Expected 😉 in: $guidance", guidance.contains("😉"))
        assertTrue("Expected period habit in: $guidance", guidance.contains("rarely ends with a period"))
        assertTrue(guidance.endsWith("."))
    }

    @Test
    fun promptGuidanceDescribesFormalStyleWithPeriodsAndNoEmoji() {
        val messages = listOf(
            "Good morning. Thank you for sending over the schedule for Thursday, and please let me know if that time works for everyone involved.",
            "Good morning. I appreciate the thoughtful follow-up, and I will share the updated directions once the booking is confirmed.",
            "Good morning. Please let me know whether the courtyard location is convenient, and I will meet you there at seven o'clock.",
        )
        val guidance = VoiceStyleAnalyzer.analyze(messages).toPromptGuidance()
        assertTrue("Expected formal in: $guidance", guidance.contains("formal"))
        assertTrue("Expected skips emoji in: $guidance", guidance.contains("skips emoji"))
        assertTrue("Expected usually ends with a period in: $guidance", guidance.contains("usually ends with a period"))
        assertTrue("Expected greeting in: $guidance", guidance.contains("'good morning'"))
    }

    // ---- 13. Privacy guarantees ----

    @Test
    fun noInputMessageOrPrivateDetailsSurviveInProfileOrGuidance() {
        // Invented TEST DATA names, addresses, secret phrases, and long tokens repeated 6 times.
        val messages = listOf(
            "hey Ottoline meet me at 742 Larch Street with code 000000 and superlongtoken123",
            "hey Ottoline still at 742 Larch Street with code 000000 and superlongtoken123",
            "hey Ottoline leaving 742 Larch Street with code 000000 and superlongtoken123",
            "hey Ottoline back near 742 Larch Street with code 000000 and superlongtoken123",
            "hey Ottoline walking past 742 Larch Street with code 000000 and superlongtoken123",
            "hey Ottoline arrived at 742 Larch Street with code 000000 and superlongtoken123",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages, context = "private-label-kestrel")
        val guidance = profile.toPromptGuidance()

        val allRetainedTokens = (
            profile.emoji.topEmoji +
                profile.commonGreetings +
                profile.commonSignOffs +
                profile.abbreviationsAndSlang
            ).map { it.token }

        val forbiddenFragments = listOf(
            "Ottoline",
            "Larch",
            "Street",
            "742",
            "000000",
            "superlongtoken123",
            "meet me",
            "private-label-kestrel",
        ) + messages

        val serializedTokens = allRetainedTokens.joinToString(" ")
        for (secret in forbiddenFragments) {
            assertFalse("Secret '$secret' leaked into retained tokens: $allRetainedTokens", serializedTokens.contains(secret, ignoreCase = true))
            assertFalse("Secret '$secret' leaked into prompt guidance: $guidance", guidance.contains(secret, ignoreCase = true))
        }
        // Only the safe recurring greeting 'hey' survived.
        assertEquals(listOf("hey"), profile.commonGreetings.map { it.token })
    }

    @Test
    fun everyRetainedTokenObeysLengthAndMinimumMessageThresholds() {
        val messages = listOf(
            "hey haha ngl 😉",
            "hey haha ngl 😉",
            "hey haha 😉",
            "good morning later",
            "good morning later",
        )
        val profile = VoiceStyleAnalyzer.analyze(messages)
        val retained = profile.emoji.topEmoji +
            profile.commonGreetings +
            profile.commonSignOffs +
            profile.abbreviationsAndSlang

        for (item in retained) {
            assertTrue("Token '${item.token}' exceeds 12 chars", item.token.length <= StyleProfile.MAX_TOKEN_LENGTH)
            assertTrue(
                "Token '${item.token}' share (${item.messageShare}) implies fewer than 3 messages",
                item.messageShare * profile.messageCount >= StyleProfile.MIN_TOKEN_MESSAGES - 1e-6,
            )
        }
        assertFalse("'ngl' only appeared in 2 messages", profile.abbreviationsAndSlang.any { it.token == "ngl" })
        assertFalse("'good morning' only appeared in 2 messages", profile.commonGreetings.any { it.token == "good morning" })
        assertFalse("'later' only appeared in 2 messages", profile.commonSignOffs.any { it.token == "later" })
    }

    @Test
    fun toStringRevealsCountsOnlyAcrossAllTypes() {
        val msg = ContextMessage("dating-kestrel", "Hey Ottoline, secret code 000000 😉")
        assertFalse(msg.toString().contains("Ottoline"))
        assertFalse(msg.toString().contains("000000"))
        assertFalse(msg.toString().contains("dating-kestrel"))

        val profile = VoiceStyleAnalyzer.analyze(
            listOf(
                "hey haha ngl 😉 later",
                "hey haha ngl 😉 later",
                "hey haha ngl 😉 later",
            ),
            context = "dating-kestrel",
        )
        val profileStr = profile.toString()
        val emojiStr = profile.emoji.toString()
        val tokenStr = profile.commonGreetings.first().toString()
        val laughStr = profile.laugh.toString()

        for (leaked in listOf("dating-kestrel", "hey", "haha", "ngl", "later", "😉", "HAHA")) {
            assertFalse("Profile toString leaked '$leaked': $profileStr", profileStr.contains(leaked))
            assertFalse("EmojiHabits toString leaked '$leaked': $emojiStr", emojiStr.contains(leaked))
            assertFalse("TokenFrequency toString leaked '$leaked': $tokenStr", tokenStr.contains(leaked))
            assertFalse("LaughHabits toString leaked '$leaked': $laughStr", laughStr.contains(leaked))
        }
        assertTrue(profileStr.contains("messageCount=3"))
    }

    // ---- 14. Multiple contexts & blending ----

    @Test
    fun analyzeByContextSeparatesContextsAndNormalizesKeys() {
        val messages = listOf(
            ContextMessage("Dating", "hey u free friday 😉"),
            ContextMessage(" dating ", "haha yeah sounds fun 😉"),
            ContextMessage("DATING", "hey haha cant wait 😉"),
            ContextMessage("Friends", "LOL BRO THAT WAS WILD"),
            ContextMessage("friends", "lol dude see ya later"),
            ContextMessage("friends", "lol bro grab pizza later"),
        )
        val profiles = VoiceStyleAnalyzer.analyzeByContext(messages)
        assertEquals(setOf("dating", "friends"), profiles.keys)

        val dating = profiles.getValue("dating")
        val friends = profiles.getValue("friends")
        assertEquals(3, dating.messageCount)
        assertEquals(3, friends.messageCount)
        assertEquals(1.0, dating.emoji.messagesWithEmojiRate, 1e-6)
        assertEquals(0.0, friends.emoji.messagesWithEmojiRate, 1e-6)
        assertEquals(LaughStyle.HAHA, dating.laugh.primaryStyle)
        assertEquals(LaughStyle.LOL, friends.laugh.primaryStyle)
    }

    @Test
    fun analyzeByContextMapOverloadMatchesListOverload() {
        val mapResult = VoiceStyleAnalyzer.analyzeByContext(
            mapOf(
                "Dating" to listOf("hey 😉", "hey 😉", "hey 😉"),
                "Work" to listOf("Good morning.", "Good morning.", "Good morning."),
            ),
        )
        assertEquals(setOf("dating", "work"), mapResult.keys)
        assertTrue(mapResult.getValue("work").formalityScore > mapResult.getValue("dating").formalityScore)
    }

    @Test
    fun blendingRespectsZeroOneAndIntermediateWeights() {
        val casual = VoiceStyleAnalyzer.analyze(
            listOf(
                "hey haha u up 😉",
                "hey haha ngl 😉",
                "hey haha omw 😉",
                "hey haha bet 😉",
            ),
            context = "dating",
        )
        val formal = VoiceStyleAnalyzer.analyze(
            listOf(
                "Good morning. Please let me know whether Thursday afternoon still works for our meeting, thanks.",
                "Good morning. I reviewed the notes carefully and appreciate your help, thanks.",
                "Good morning. Let us confirm the schedule before noon tomorrow, thanks.",
                "Good morning. Looking forward to speaking with you soon, thanks.",
            ),
            context = "work",
        )

        val zeroBlend = casual.blendWith(formal, otherWeight = 0.0)
        assertEquals(casual, zeroBlend)

        val fullBlend = casual.blendWith(formal, otherWeight = 1.0, context = "work")
        assertEquals(formal, fullBlend)

        val midBlend = StyleProfile.blend(casual, formal, secondaryWeight = 0.5, context = "blended")
        assertEquals("blended", midBlend.context)
        assertEquals(8, midBlend.messageCount)
        assertEquals((casual.formalityScore + formal.formalityScore) / 2.0, midBlend.formalityScore, 1e-6)
        assertEquals(0.5, midBlend.emoji.messagesWithEmojiRate, 1e-6)
        assertEquals(0.5, midBlend.capitalization.lowercaseStartRate, 1e-6)

        val quarterBlend = casual.blendWith(formal, otherWeight = 0.25)
        assertTrue(
            "25% formal blend (${quarterBlend.formalityScore}) should stay closer to casual (${casual.formalityScore}) than 50% blend (${midBlend.formalityScore})",
            quarterBlend.formalityScore > casual.formalityScore && quarterBlend.formalityScore < midBlend.formalityScore,
        )
    }

    @Test
    fun blendingWithEmptyProfileReturnsNonEmptyProfile() {
        val filled = VoiceStyleAnalyzer.analyze(listOf("hey 😉", "hey 😉", "hey 😉"), context = "dating")
        val empty = StyleProfile.empty("friends")

        val leftEmpty = empty.blendWith(filled, otherWeight = 0.5, context = "mixed")
        assertEquals("mixed", leftEmpty.context)
        assertEquals(filled.messageCount, leftEmpty.messageCount)
        assertEquals(filled.formalityScore, leftEmpty.formalityScore, 1e-9)

        val rightEmpty = filled.blendWith(empty, otherWeight = 0.5, context = "mixed")
        assertEquals(filled.messageCount, rightEmpty.messageCount)

        val bothEmpty = empty.blendWith(StyleProfile.empty("other"), otherWeight = 0.5, context = "none")
        assertEquals(0, bothEmpty.messageCount)
    }

    @Test
    fun blendedProfilePreservesPrivacyAndCountsOnlyToString() {
        val first = VoiceStyleAnalyzer.analyze(
            listOf(
                "hey Ottoline haha 😉",
                "hey Ottoline haha 😉",
                "hey Ottoline haha 😉",
            ),
            context = "dating",
        )
        val second = VoiceStyleAnalyzer.analyze(
            listOf(
                "good morning Kestrel lol",
                "good morning Kestrel lol",
                "good morning Kestrel lol",
            ),
            context = "friends",
        )

        val blended = first.blendWith(second, otherWeight = 0.5, context = "mixed")
        val guidance = blended.toPromptGuidance()
        val str = blended.toString()

        assertFalse(guidance.contains("Ottoline"))
        assertFalse(guidance.contains("Kestrel"))
        assertFalse(str.contains("mixed"))
        assertFalse(str.contains("haha"))
        assertFalse(str.contains("😉"))
        assertEquals(LaughStyle.MIXED, blended.laugh.primaryStyle)
        assertTrue(blended.commonGreetings.all { it.token.length <= StyleProfile.MAX_TOKEN_LENGTH })
    }
}
