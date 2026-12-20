package app.parlance.core.replycheck

import app.parlance.core.voice.VoiceStyleAnalyzer
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every chat message, draft and name below is completely invented.
 */
class ReplyCheckerTest {

    private val t0: Instant = Instant.parse("2026-12-19T12:00:00Z")

    private fun me(text: String, hoursAfter: Long? = null) =
        RecentMessage(MessageSender.ME, text, hoursAfter?.let { t0.plusSeconds(it * 3600) })

    private fun them(text: String, hoursAfter: Long? = null) =
        RecentMessage(MessageSender.THEM, text, hoursAfter?.let { t0.plusSeconds(it * 3600) })

    private val casualLowercaseProfile = VoiceStyleAnalyzer.analyze(
        listOf(
            "hey haha u free later",
            "haha yeah sounds fun",
            "omw now see u soon",
            "ngl that cafe was great",
            "wait really haha",
            "sounds good to me",
        ),
        context = "dating",
    )

    private val formalProfile = VoiceStyleAnalyzer.analyze(
        listOf(
            "Good morning. Thank you for sending over the details for Thursday, and please let me know if evening works.",
            "Hello, I appreciate the quick update. I will confirm the schedule shortly.",
            "Sounds wonderful. Looking forward to meeting at seven near the courtyard.",
            "Thank you for letting me know. Friday afternoon works very well for me.",
            "Good evening. Please take your time and let me know what suits you best.",
        ),
        context = "work",
    )

    private val emojiHeavyProfile = VoiceStyleAnalyzer.analyze(
        listOf(
            "haha sounds fun 😄🎉",
            "can't wait 🙌✨",
            "see you soon 😉☕",
            "that's awesome 😂🔥",
            "love that spot 🌮🥳",
        ),
        context = "dating",
    )

    // ---- 1. Good drafts must receive NO tips ----

    @Test fun emptyAndBlankDraftReturnNoTips() {
        assertTrue(ReplyChecker.check("").isEmpty())
        assertTrue(ReplyChecker.check("   \n\t ").isEmpty())
    }

    @Test fun goodShortWarmReplyGetsNoTips() {
        val chat = listOf(me("How was your hike?", 0), them("Super scenic! Ready for coffee later?", 1))
        val tips = ReplyChecker.check("Definitely, how about 4pm near Fern Park?", chat, now = t0.plusSeconds(2 * 3600))
        assertTrue("Expected no tips, got $tips", tips.isEmpty())
    }

    @Test fun goodCasualReplyMatchingOwnerVoiceGetsNoTips() {
        val chat = listOf(them("want to grab tacos tonight?", 0))
        val tips = ReplyChecker.check("haha yes definitely, what time works", chat, casualLowercaseProfile, now = t0.plusSeconds(600))
        assertTrue("Expected no tips, got $tips", tips.isEmpty())
    }

    @Test fun goodFormalReplyMatchingFormalVoiceGetsNoTips() {
        val chat = listOf(them("Does Thursday at seven still work for you?", 0))
        val tips = ReplyChecker.check("Yes, Thursday at seven works well for me.", chat, formalProfile, now = t0.plusSeconds(600))
        assertTrue("Expected no tips, got $tips", tips.isEmpty())
    }

    @Test fun twoQuestionsInDraftGetNoTip() {
        val chat = listOf(them("Just finished work!", 0))
        val tips = ReplyChecker.check("Nice! How did the presentation go? Want to celebrate with dinner?", chat)
        assertTrue(tips.isEmpty())
    }

    @Test fun ordinaryApologyForBeingLateIsNotSelfDeprecation() {
        val chat = listOf(them("See you soon!", 0))
        val tips = ReplyChecker.check("Sorry I'm running 5 minutes late, parking was packed!", chat)
        assertTrue(tips.isEmpty())
    }

    @Test fun normalExclamationOrEllipsisOrTwoCharQuestionMarkGetsNoTip() {
        val chat = listOf(them("Guess who won tickets!", 0))
        assertTrue(ReplyChecker.check("No way?! That is awesome!", chat).isEmpty())
        assertTrue(ReplyChecker.check("Hmm... let me check my calendar", chat).isEmpty())
    }

    @Test fun harmlessShortAcronymsLikeNycOrOmgDoNotTriggerAllCaps() {
        val chat = listOf(them("Where did you grow up?", 0))
        assertTrue(ReplyChecker.check("Just outside NYC, loved visiting ASAP whenever I could!", chat).isEmpty())
    }

    @Test fun thoughtfulCheckInAfterLongGapGetsNoLowEffortTip() {
        val chat = listOf(them("Busy week ahead!", 0))
        val tips = ReplyChecker.check(
            "Hey! Hope the busy week wrapped up nicely—still want to check out that bookshop?",
            chat,
            now = t0.plusSeconds(72 * 3600),
        )
        assertTrue(tips.isEmpty())
    }

    @Test fun shortHeyDuringActiveChatGetsNoLowEffortGapTip() {
        val chat = listOf(them("Online now!", 0))
        val tips = ReplyChecker.check("Hey", chat, now = t0.plusSeconds(3600))
        assertTrue(tips.isEmpty())
    }

    // ---- 2. Length & multiple questions ----

    @Test fun muchLongerDraftThanTheirShortMessagesGetsInfoTip() {
        val chat = listOf(them("Sounds good", 0), them("See you soon", 1), them("Can't wait", 2))
        val longDraft = "I had the most incredible afternoon wandering down by the river and stopping into three different little bakeries because I couldn't decide between sourdough and croissants and then I remembered you mentioned loving espresso so I also looked up that new roaster across town for Saturday."
        val tip = ReplyChecker.check(longDraft, chat).single { it.kind == ReplyTipKind.MUCH_LONGER_THAN_THEIRS }
        assertEquals(TipSeverity.INFO, tip.severity)
        assertEquals(listOf(TextSpan(0, longDraft.length)), tip.spans)
    }

    @Test fun longDraftMatchingTheirLongMessagesGetsNoLengthTip() {
        val longThem = "I had a really fun weekend visiting my sister up north and we ended up hiking three trails near the lake before finding a cozy diner for pancakes."
        val chat = listOf(them(longThem, 0), them(longThem, 1))
        val draft = "That sounds amazing! I spent Saturday cleaning up my bike and riding down the east path, then grabbed ramen near Larch Street with a friend from college."
        assertTrue(ReplyChecker.check(draft, chat).none { it.kind == ReplyTipKind.MUCH_LONGER_THAN_THEIRS })
    }

    @Test fun threeOrMoreQuestionsTriggersMultipleQuestionsWithExactSpans() {
        val draft = "How was work? Did you try the cafe? Free Friday?"
        val tip = ReplyChecker.check(draft, listOf(them("Hi!"))).single { it.kind == ReplyTipKind.MULTIPLE_QUESTIONS }
        assertEquals(TipSeverity.INFO, tip.severity)
        assertEquals(3, tip.spans.size)
        for (span in tip.spans) {
            assertEquals("?", draft.substring(span.start, span.endExclusive))
        }
    }

    @Test fun doubledQuestionMarksCountAsSingleQuestionEach() {
        val draft = "Wait really?? Are you serious??"
        assertTrue(ReplyChecker.check(draft, listOf(them("Yes!"))).none { it.kind == ReplyTipKind.MULTIPLE_QUESTIONS })
    }

    // ---- 3. Double-texting, low-effort after gap & repeated message ----

    @Test fun doubleTextingWhileWaitingForReplyTriggersInfoTip() {
        val chat = listOf(them("Hey!", 0), me("Want to grab coffee tomorrow?", 1))
        val tips = ReplyChecker.check("Also I found a great new cafe nearby", chat, now = t0.plusSeconds(3 * 3600))
        assertTrue(tips.any { it.kind == ReplyTipKind.DOUBLE_TEXTING && it.severity == TipSeverity.INFO })
    }

    @Test fun singleMeMessageOlderThan24hDoesNotTriggerDoubleTexting() {
        val chat = listOf(them("Hey!", 0), me("Have a good trip!", 1))
        val tips = ReplyChecker.check("Hope you made it back safe—how was the trip?", chat, now = t0.plusSeconds(60 * 3600))
        assertTrue(tips.none { it.kind == ReplyTipKind.DOUBLE_TEXTING })
    }

    @Test fun twoConsecutiveUnansweredMeMessagesStillTriggerDoubleTextingEvenAfter24h() {
        val chat = listOf(them("Hey!", 0), me("How was your day?", 1), me("Hope it went well!", 30))
        val tips = ReplyChecker.check("Checking in again!", chat, now = t0.plusSeconds(72 * 3600))
        assertTrue(tips.any { it.kind == ReplyTipKind.DOUBLE_TEXTING })
    }

    @Test fun lowEffortHeyAfterLongGapTriggersInfoTip() {
        val chat = listOf(them("Talk soon!", 0))
        val tips = ReplyChecker.check("hey", chat, now = t0.plusSeconds(72 * 3600))
        assertTrue(tips.any { it.kind == ReplyTipKind.LOW_EFFORT_AFTER_GAP })
    }

    @Test fun lowEffortWydAfterLongGapTriggersInfoTip() {
        val chat = listOf(them("Catch you later!", 0))
        val tips = ReplyChecker.check("wyd?", chat, now = t0.plusSeconds(96 * 3600))
        assertTrue(tips.any { it.kind == ReplyTipKind.LOW_EFFORT_AFTER_GAP })
    }

    @Test fun exactRepeatedMessageTriggersRepeatedTip() {
        val chat = listOf(me("Want to grab coffee this weekend?", 0), them("Maybe!", 1))
        val tips = ReplyChecker.check("want to grab coffee this weekend", chat, now = t0.plusSeconds(2 * 3600))
        assertTrue(tips.any { it.kind == ReplyTipKind.REPEATED_MESSAGE })
    }

    @Test fun nearDuplicateRepeatedMessageTriggersRepeatedTip() {
        val chat = listOf(me("Did you see that new movie yet?", 0), them("Not yet", 1))
        val tips = ReplyChecker.check("Did you see that new movie yet", chat)
        assertTrue(tips.any { it.kind == ReplyTipKind.REPEATED_MESSAGE })
    }

    @Test fun distinctFollowUpDoesNotTriggerRepeatedTip() {
        val chat = listOf(me("Did you see that new movie yet?", 0), them("Not yet!", 1))
        val tips = ReplyChecker.check("We could catch the Friday evening showing if you want", chat)
        assertTrue(tips.none { it.kind == ReplyTipKind.REPEATED_MESSAGE })
    }

    // ---- 4. ALL CAPS & excessive punctuation ----

    @Test fun longAllCapsWordTriggersAllCapsWithExactSpan() {
        val draft = "I am SERIOUSLY excited for Friday"
        val tip = ReplyChecker.check(draft, listOf(them("Same!"))).single { it.kind == ReplyTipKind.ALL_CAPS }
        assertEquals(TipSeverity.INFO, tip.severity)
        assertEquals(listOf("SERIOUSLY"), tip.spans.map { draft.substring(it.start, it.endExclusive) })
    }

    @Test fun multipleShortAllCapsWordsTriggerAllCaps() {
        val draft = "WAIT WHAT did they say?"
        val tip = ReplyChecker.check(draft, listOf(them("Wild story"))).single { it.kind == ReplyTipKind.ALL_CAPS }
        assertEquals(listOf("WAIT", "WHAT"), tip.spans.map { draft.substring(it.start, it.endExclusive) })
    }

    @Test fun runOfExclamationMarksTriggersExcessivePunctuationWithSpan() {
        val draft = "That sounds great!!!!"
        val tip = ReplyChecker.check(draft, listOf(them("See you then"))).single { it.kind == ReplyTipKind.EXCESSIVE_PUNCTUATION }
        assertEquals("!!!!", draft.substring(tip.spans.single().start, tip.spans.single().endExclusive))
    }

    @Test fun mixedRunOfPunctuationTriggersExcessivePunctuation() {
        val draft = "Wait really?!?! See you soon"
        val tip = ReplyChecker.check(draft, listOf(them("Yes"))).single { it.kind == ReplyTipKind.EXCESSIVE_PUNCTUATION }
        assertEquals("?!?!", draft.substring(tip.spans.single().start, tip.spans.single().endExclusive))
    }

    // ---- 5. Emoji mismatch ----

    @Test fun heavyEmojiWhenOwnerAndTheyRarelyUseEmojiTriggersMismatch() {
        val chat = listOf(them("Sounds good.", 0), them("See you at seven.", 1))
        val draft = "Awesome 🎉🥳🙌🔥✨"
        val tip = ReplyChecker.check(draft, chat, formalProfile).single { it.kind == ReplyTipKind.EMOJI_MISMATCH }
        assertEquals(TipSeverity.INFO, tip.severity)
        assertEquals(5, tip.spans.size)
    }

    @Test fun heavyEmojiAllowedWhenOwnerStyleUsesEmojiOften() {
        val chat = listOf(them("Can't wait! 😄🎉", 0), them("See you soon! ✨🔥", 1))
        val draft = "So excited 🎉🙌✨😄"
        assertTrue(ReplyChecker.check(draft, chat, emojiHeavyProfile).none { it.kind == ReplyTipKind.EMOJI_MISMATCH })
    }

    // ---- 6. Self-deprecation ----

    @Test fun sorryImBoringTriggersSelfDeprecationWithSpan() {
        val draft = "Sorry I'm boring, I just stayed home reading"
        val tip = ReplyChecker.check(draft, listOf(them("What did you do?"))).single { it.kind == ReplyTipKind.SELF_DEPRECATION }
        assertEquals(TipSeverity.INFO, tip.severity)
        assertEquals("Sorry I'm boring", draft.substring(tip.spans.single().start, tip.spans.single().endExclusive))
    }

    @Test fun sorryToBotherYouTriggersSelfDeprecation() {
        val draft = "Sorry to bother you, just checking on Saturday"
        assertTrue(ReplyChecker.check(draft, listOf(them("Hey"))).any { it.kind == ReplyTipKind.SELF_DEPRECATION })
    }

    @Test fun imSoAwkwardTriggersSelfDeprecation() {
        val draft = "Haha I'm so awkward at small talk"
        assertTrue(ReplyChecker.check(draft, listOf(them("No worries"))).any { it.kind == ReplyTipKind.SELF_DEPRECATION })
    }

    @Test fun youProbablyDontWantToTalkTriggersSelfDeprecation() {
        val draft = "You probably don't want to talk to me anyway"
        assertTrue(ReplyChecker.check(draft, listOf(them("Hey"))).any { it.kind == ReplyTipKind.SELF_DEPRECATION })
    }

    // ---- 7. Not sounding like him (StyleProfile) ----

    @Test fun formalCapitalAndPeriodForLowercaseOwnerTriggersNotSoundingLikeYou() {
        val chat = listOf(them("want coffee later?", 0))
        val draft = "That would be delightful."
        val tip = ReplyChecker.check(draft, chat, casualLowercaseProfile).single { it.kind == ReplyTipKind.NOT_SOUNDING_LIKE_YOU }
        assertEquals(TipSeverity.INFO, tip.severity)
    }

    @Test fun stiffFormalTemplateTriggersNotSoundingLikeYouForCasualOwner() {
        val chat = listOf(them("hey!", 0))
        val draft = "I hope this message finds you well, free Friday?"
        assertTrue(ReplyChecker.check(draft, chat, casualLowercaseProfile).any { it.kind == ReplyTipKind.NOT_SOUNDING_LIKE_YOU })
    }

    @Test fun heavySlangLowercaseDraftTriggersNotSoundingLikeYouForFormalOwner() {
        val chat = listOf(them("How does Friday look?", 0))
        val draft = "ngl bro idk wyd later"
        assertTrue(ReplyChecker.check(draft, chat, formalProfile).any { it.kind == ReplyTipKind.NOT_SOUNDING_LIKE_YOU })
    }

    @Test fun sparseStyleProfileDoesNotTriggerVoiceMismatch() {
        val tinyProfile = VoiceStyleAnalyzer.analyze(listOf("hey", "lol"))
        val tips = ReplyChecker.check("Sounds wonderful.", listOf(them("Coffee?")), tinyProfile)
        assertTrue(tips.none { it.kind == ReplyTipKind.NOT_SOUNDING_LIKE_YOU })
    }

    // ---- 8. Pressure / coercion (CAUTION) ----

    @Test fun whyArentYouAnsweringTriggersPressureCautionWithSpan() {
        val draft = "Hey why aren't you answering me?"
        val tip = ReplyChecker.check(draft, listOf(them("Busy day"))).single { it.kind == ReplyTipKind.PRESSURE }
        assertEquals(TipSeverity.CAUTION, tip.severity)
        assertEquals("why aren't you answering", draft.substring(tip.spans.single().start, tip.spans.single().endExclusive))
    }

    @Test fun answerMeTriggersPressureCaution() {
        val draft = "Answer me when you see this"
        val tip = ReplyChecker.check(draft).single { it.kind == ReplyTipKind.PRESSURE }
        assertEquals(TipSeverity.CAUTION, tip.severity)
        assertEquals("Answer me", draft.substring(tip.spans.single().start, tip.spans.single().endExclusive))
    }

    @Test fun youOweMeTriggersPressureCaution() {
        val draft = "After I drove out there you owe me a dinner"
        val tip = ReplyChecker.check(draft).single { it.kind == ReplyTipKind.PRESSURE }
        assertEquals(TipSeverity.CAUTION, tip.severity)
        assertEquals("you owe me", draft.substring(tip.spans.single().start, tip.spans.single().endExclusive))
    }

    @Test fun fiveQuestionMarksTriggersPressureCautionNotJustPunctuation() {
        val draft = "Hello?????"
        val tips = ReplyChecker.check(draft)
        val pressure = tips.single { it.kind == ReplyTipKind.PRESSURE }
        assertEquals(TipSeverity.CAUTION, pressure.severity)
        assertTrue(tips.none { it.kind == ReplyTipKind.EXCESSIVE_PUNCTUATION })
    }

    @Test fun stopIgnoringMeTriggersPressureCaution() {
        val draft = "Stop ignoring me and text back"
        val tip = ReplyChecker.check(draft).single { it.kind == ReplyTipKind.PRESSURE }
        assertEquals(TipSeverity.CAUTION, tip.severity)
    }

    @Test fun whyDidntYouReplyTriggersPressureCaution() {
        val draft = "Why didn't you reply yesterday?"
        assertTrue(ReplyChecker.check(draft).any { it.kind == ReplyTipKind.PRESSURE && it.severity == TipSeverity.CAUTION })
    }

    @Test fun helloQuestionExclamationTriggersPressureCaution() {
        val draft = "Hello?!"
        assertTrue(ReplyChecker.check(draft).any { it.kind == ReplyTipKind.PRESSURE && it.severity == TipSeverity.CAUTION })
    }

    @Test fun pressureTipAlwaysRanksFirstWhenMultipleTipsFire() {
        val draft = "ANSWER ME why aren't you answering?????"
        val tips = ReplyChecker.check(draft, listOf(me("Earlier note")))
        assertEquals(ReplyTipKind.PRESSURE, tips.first().kind)
        assertEquals(TipSeverity.CAUTION, tips.first().severity)
    }

    // ---- 9. Tone, non-blocking & privacy ----

    @Test fun allExplanationsAreShortAndKindNeverHarshOrBlocking() {
        val harsh = listOf("forbidden", "blocked", "cannot send", "pathetic", "stupid", "creepy", "loser")
        for (kind in ReplyTipKind.entries) {
            assertTrue("Explanation too long (${kind.explanation.length}): ${kind.explanation}", kind.explanation.length in 20..160)
            for (word in harsh) {
                assertFalse("Explanation for $kind should not contain '$word'", kind.explanation.contains(word, ignoreCase = true))
            }
        }
    }

    @Test fun spansAreAlwaysValidBoundsInsideDraft() {
        val draft = "WAIT why aren't you answering? Sorry I'm boring! Really? Free Friday? Saturday? Sunday? 🎉🥳🔥✨"
        val tips = ReplyChecker.check(draft, listOf(me("prev"), them("ok"), them("busy")), formalProfile)
        assertTrue(tips.isNotEmpty())
        for (tip in tips) {
            for (span in tip.spans) {
                assertTrue(span.start in 0..draft.length)
                assertTrue(span.endExclusive in span.start..draft.length)
            }
        }
    }

    @Test fun toStringNeverLeaksDraftOrChatText() {
        val secretName = "Ottoline"
        val secretPlace = "Larch Cafe"
        val msg = them("Meet $secretName at $secretPlace")
        val draft = "Answer me $secretName at $secretPlace!!!!"
        val tips = ReplyChecker.check(draft, listOf(msg))
        assertTrue(tips.isNotEmpty())
        assertFalse(msg.toString().contains(secretName))
        assertFalse(msg.toString().contains(secretPlace))
        for (tip in tips) {
            assertFalse(tip.toString().contains(secretName))
            assertFalse(tip.toString().contains(secretPlace))
            assertFalse(tip.explanation.contains(secretName))
        }
    }

    @Test fun singleQuestionAndShortDraftWithNoProfileGetsNoTips() {
        assertTrue(ReplyChecker.check("Want to grab coffee Saturday morning?").isEmpty())
    }

    @Test fun emojiMismatchWorksWithoutStyleProfileWhenTheyUseNoEmoji() {
        val chat = listOf(them("Sounds good", 0), them("See you Friday", 1))
        val tips = ReplyChecker.check("Can't wait 🎉🥳🙌🔥✨", chat, styleProfile = null)
        assertTrue(tips.any { it.kind == ReplyTipKind.EMOJI_MISMATCH })
    }

    @Test fun deterministicAcrossRepeatedCalls() {
        val chat = listOf(me("Hi", 0), them("Hello", 1))
        val draft = "SERIOUSLY why aren't you answering? Free? Tomorrow? Friday?"
        assertEquals(ReplyChecker.check(draft, chat, casualLowercaseProfile, t0), ReplyChecker.check(draft, chat, casualLowercaseProfile, t0))
    }
}
