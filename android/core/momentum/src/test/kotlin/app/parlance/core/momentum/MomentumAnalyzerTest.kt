package app.parlance.core.momentum

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every message, name and conversation below is completely invented.
 */
class MomentumAnalyzerTest {

    private val t0: Instant = Instant.parse("2026-12-19T12:00:00Z")

    private fun me(text: String, minutesAfter: Long? = null) =
        ChatMessage(Sender.ME, text, minutesAfter?.let { t0.plusSeconds(it * 60) })

    private fun them(text: String, minutesAfter: Long? = null) =
        ChatMessage(Sender.THEM, text, minutesAfter?.let { t0.plusSeconds(it * 60) })

    private fun unknown(text: String, minutesAfter: Long? = null) =
        ChatMessage(Sender.UNKNOWN, text, minutesAfter?.let { t0.plusSeconds(it * 60) })

    // ---- 1. Empty & unknown handling ----

    @Test fun emptyChatReturnsZeroBalanceAndNewMatch() {
        val report = MomentumAnalyzer.analyze(emptyList())
        assertEquals(0, report.balance.meMessageCount)
        assertEquals(0, report.balance.themMessageCount)
        assertEquals(0.0, report.balance.meMessageShare, 1e-9)
        assertFalse(report.balance.unansweredQuestionFromThem)
        assertEquals(0, report.balance.consecutiveMeMessagesWithoutReply)
        assertNull(report.balance.timeSinceTheirLastMessage)
        assertEquals(ConversationStage.NEW_MATCH, report.stage.stage)
    }

    @Test fun unknownSenderMessagesAreCountedSeparatelyAndExcludedFromShares() {
        val chat = listOf(unknown("Mystery line"), me("Hi!"), them("Hey there!"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(1, report.balance.unknownMessageCount)
        assertEquals(0.5, report.balance.meMessageShare, 1e-6)
        assertEquals(0.5, report.balance.themMessageShare, 1e-6)
    }

    @Test fun onlyUnknownMessagesKeepZeroShares() {
        val report = MomentumAnalyzer.analyze(listOf(unknown("One"), unknown("Two")))
        assertEquals(2, report.balance.unknownMessageCount)
        assertEquals(0.0, report.balance.meMessageShare, 1e-9)
        assertEquals(0.0, report.balance.themMessageShare, 1e-9)
    }

    // ---- 2. Balance metrics ----

    @Test fun balancedChatReportsEqualMessageAndWordShares() {
        val chat = listOf(
            me("Hey how was your weekend?"),
            them("Pretty great, hiked near Larch!"),
            me("Nice, I love that trail!"),
            them("We should compare favorite spots!"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(0.5, report.balance.meMessageShare, 1e-6)
        assertEquals(0.5, report.balance.themMessageShare, 1e-6)
        assertEquals(0.5, report.balance.meWordShare, 0.05)
    }

    @Test fun oneSidedWordShareHighlightsLongMonologues() {
        val chat = listOf(
            me("I went to the bookstore and found three old photography manuals and walked down by the river and grabbed espresso on the way back."),
            them("Nice"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertTrue(report.balance.meWordShare > 0.90)
        assertTrue(report.balance.themWordShare < 0.10)
    }

    @Test fun questionCountsAndSharesMeasureBothSides() {
        val chat = listOf(
            me("How was your week?"),
            them("Good! What about yours?"),
            me("Busy, did you try that cafe?"),
            them("Not yet, is it worth going?"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(2, report.balance.meQuestionCount)
        assertEquals(2, report.balance.themQuestionCount)
        assertEquals(0.5, report.balance.meQuestionShare, 1e-6)
        assertEquals(0.5, report.balance.themQuestionShare, 1e-6)
    }

    @Test fun implicitQuestionWithoutQuestionMarkCountsAsQuestion() {
        val chat = listOf(me("Hey"), them("hey how are you doing"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(1, report.balance.themQuestionCount)
        assertTrue(report.balance.unansweredQuestionFromThem)
    }

    @Test fun unansweredQuestionTrueWhenTheirLastMessageAsksQuestion() {
        val chat = listOf(me("Just got home"), them("Nice! How was the show?"))
        val report = MomentumAnalyzer.analyze(chat)
        assertTrue(report.balance.unansweredQuestionFromThem)
        assertEquals(NextStep.ANSWER_THEIR_QUESTION, report.nextSteps.first().step)
    }

    @Test fun unansweredQuestionTrueWhenTheySentQuestionThenFollowUp() {
        val chat = listOf(me("Hey"), them("Are you free Friday?"), them("No rush at all"))
        val report = MomentumAnalyzer.analyze(chat)
        assertTrue(report.balance.unansweredQuestionFromThem)
    }

    @Test fun unansweredQuestionFalseOnceMeReplies() {
        val chat = listOf(them("Are you free Friday?"), me("Yes, evening works!"))
        val report = MomentumAnalyzer.analyze(chat)
        assertFalse(report.balance.unansweredQuestionFromThem)
    }

    @Test fun consecutiveMeMessagesCountsDoubleAndTripleTexting() {
        val chat = listOf(them("Sounds fun"), me("Awesome"), me("Also I saw that band is playing"), me("Let me know!"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(3, report.balance.consecutiveMeMessagesWithoutReply)
    }

    @Test fun consecutiveMeMessagesResetsToZeroAfterTheirReply() {
        val chat = listOf(me("Hey"), me("Quick question"), them("Sure what's up?"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(0, report.balance.consecutiveMeMessagesWithoutReply)
    }

    @Test fun consecutiveMeMessagesIgnoresInterleavedUnknown() {
        val chat = listOf(them("Hi"), me("One"), unknown("System note"), me("Two"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(2, report.balance.consecutiveMeMessagesWithoutReply)
    }

    @Test fun timeSinceTheirLastMessageComputedFromNow() {
        val chat = listOf(them("Hey!", 0), me("Hi!", 10))
        val now = t0.plusSeconds(6 * 3600)
        val report = MomentumAnalyzer.analyze(chat, now = now)
        assertEquals(Duration.ofHours(6), report.balance.timeSinceTheirLastMessage)
    }

    @Test fun timeSinceTheirLastMessageNullWithoutNowOrTimestamps() {
        val report = MomentumAnalyzer.analyze(listOf(them("Hi", 0)), now = null)
        assertNull(report.balance.timeSinceTheirLastMessage)
        val reportNoTs = MomentumAnalyzer.analyze(listOf(them("Hi")), now = t0)
        assertNull(reportNoTs.balance.timeSinceTheirLastMessage)
    }

    @Test fun timeSinceTheirLastMessageClampsNegativeClockSkewToZero() {
        val report = MomentumAnalyzer.analyze(listOf(them("Hi", 60)), now = t0)
        assertEquals(Duration.ZERO, report.balance.timeSinceTheirLastMessage)
    }

    // ---- 3. Timing & trends ----

    @Test fun timingWithheldWhenFewerThanTwoReplySamples() {
        val chat = listOf(me("Hey", 0), them("Hi!", 15))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(1, report.timing.themReplySampleCount)
        assertNull(report.timing.themMedianReplyTime)
        assertEquals(ReplyTrend.INSUFFICIENT_DATA, report.timing.themTrend)
    }

    @Test fun timingComputesExactOddAndEvenMedians() {
        val chat = listOf(
            me("1", 0),
            them("a", 10),   // them: 10m
            me("2", 16),     // me: 6m
            them("b", 46),   // them: 30m
            me("3", 66),     // me: 20m
            them("c", 86),   // them: 20m -> median of [10, 20, 30] = 20m
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(Duration.ofMinutes(13), report.timing.meMedianReplyTime) // avg(6, 20)
        assertEquals(Duration.ofMinutes(20), report.timing.themMedianReplyTime)
        assertEquals(ReplyTrend.INSUFFICIENT_DATA, report.timing.themTrend) // only 3 samples
    }

    @Test fun timingDetectsSpeedingUpTrend() {
        val chat = listOf(
            me("1", 0), them("a", 120),   // 120m
            me("2", 130), them("b", 230), // 100m
            me("3", 235), them("c", 250), // 15m
            me("4", 255), them("d", 265), // 10m
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ReplyTrend.SPEEDING_UP, report.timing.themTrend)
    }

    @Test fun timingDetectsSlowingDownTrend() {
        val chat = listOf(
            me("1", 0), them("a", 5),     // 5m
            me("2", 10), them("b", 18),   // 8m
            me("3", 25), them("c", 145),  // 120m
            me("4", 150), them("d", 390), // 240m
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ReplyTrend.SLOWING_DOWN, report.timing.themTrend)
    }

    @Test fun timingDetectsSteadyTrendWhenReplyTimesStaySimilar() {
        val chat = listOf(
            me("1", 0), them("a", 15),
            me("2", 25), them("b", 42),
            me("3", 50), them("c", 66),
            me("4", 75), them("d", 90),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ReplyTrend.STEADY, report.timing.themTrend)
    }

    @Test fun timingIgnoresOutOfOrderNegativeTimestamps() {
        val chat = listOf(me("1", 50), them("a", 10), me("2", 60), them("b", 70))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(1, report.timing.themReplySampleCount)
        assertNull(report.timing.themMedianReplyTime)
    }

    // ---- 4. Stage detection ----

    @Test fun stageNewMatchForShortOpeningExchange() {
        val chat = listOf(me("Hey! Loved your mountain photo."), them("Thanks! That was up by Fern Ridge."))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.NEW_MATCH, report.stage.stage)
        assertTrue(StageEvidence.FEW_MESSAGES in report.stage.evidence)
    }

    @Test fun stageGettingToKnowForMidLengthActiveChat() {
        val chat = listOf(
            me("Hey! How is your week going?"),
            them("Pretty busy, wrapping up a project."),
            me("What kind of project?"),
            them("Restoring an old bicycle frame."),
            me("That sounds super cool!"),
            them("It has been fun so far."),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.GETTING_TO_KNOW, report.stage.stage)
        assertTrue(StageEvidence.BACK_AND_FORTH_EXCHANGE in report.stage.evidence)
    }

    @Test fun stageReadyToAskOutForWarmBalancedLongerChat() {
        val chat = listOf(
            me("Hey! Loved your hiking photo."),
            them("Thanks! Do you hike much?"),
            me("Every chance I get on weekends."),
            them("Same, especially autumn mornings."),
            me("Have you tried the east ridge trail?"),
            them("Not yet, I heard the view is great."),
            me("It really is, plus there is a bakery nearby."),
            them("Oh now you have my attention!"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.READY_TO_ASK_OUT, report.stage.stage)
        assertTrue(StageEvidence.WARM_BALANCED_ENGAGEMENT in report.stage.evidence)
        assertTrue(report.nextSteps.any { it.step == NextStep.SUGGEST_A_DATE })
    }

    @Test fun stagePlanningWhenTimeAndMeetupAppear() {
        val chat = listOf(
            me("We have been talking about that cafe all week."),
            them("True! Want to grab coffee Saturday at 10am?"),
            me("Saturday morning works great for me."),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.PLANNING, report.stage.stage)
        assertTrue(StageEvidence.PLAN_LANGUAGE_PRESENT in report.stage.evidence)
        assertTrue(report.nextSteps.any { it.step == NextStep.CONFIRM_THE_PLAN })
    }

    @Test fun stagePlanningWhenActivityAndTimeSpanRecentMessages() {
        val chat = listOf(
            me("Want to grab drinks sometime soon?"),
            them("Yes! How about Friday at 8?"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.PLANNING, report.stage.stage)
    }

    @Test fun stageAfterDateRecognizesPostDateMessages() {
        val chat = listOf(
            them("Just made it home safe!"),
            them("Had such a great time tonight."),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.AFTER_DATE, report.stage.stage)
        assertTrue(StageEvidence.POST_DATE_LANGUAGE_PRESENT in report.stage.evidence)
        assertTrue(report.nextSteps.any { it.step == NextStep.SHARE_SOMETHING })
    }

    @Test fun stageAfterDateRecognizesThanksForDinner() {
        val chat = listOf(me("Hope you got home alright!"), them("I did, thanks for dinner!"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.AFTER_DATE, report.stage.stage)
    }

    @Test fun stageQuietAfter72HoursOfSilence() {
        val chat = listOf(
            me("Hey how was your week?", 0),
            them("Pretty good!", 15),
            me("Nice, anything fun planned?", 30),
        )
        val now = t0.plusSeconds(80 * 3600)
        val report = MomentumAnalyzer.analyze(chat, now = now)
        assertEquals(ConversationStage.QUIET, report.stage.stage)
        assertTrue(StageEvidence.LONG_SILENCE in report.stage.evidence)
        val checkIn = report.nextSteps.first { it.step == NextStep.CHECK_IN_LATER }
        assertNotNull(checkIn.suggestedDelay)
        assertTrue(checkIn.suggestedDelay!! >= Duration.ofHours(24))
    }

    @Test fun stageQuietWithTripleUnansweredStreakSuggestsGiveSpace() {
        val chat = listOf(
            them("Hey!", 0),
            me("Hi there!", 5),
            me("How is your day going?", 60),
            me("Hope work isn't too hectic", 2000),
        )
        val now = t0.plusSeconds(36 * 3600)
        val report = MomentumAnalyzer.analyze(chat, now = now)
        assertEquals(ConversationStage.QUIET, report.stage.stage)
        assertTrue(StageEvidence.UNANSWERED_STREAK in report.stage.evidence)
        assertTrue(report.nextSteps.any { it.step == NextStep.GIVE_SPACE })
    }

    @Test fun fadingConversationWithSlowingRepliesDoesNotPushReadyToAskOut() {
        val chat = listOf(
            me("Hey how are you?", 0), them("Good thanks!", 5),
            me("Do anything fun lately?", 10), them("Just relaxing", 16),
            me("Read any good books?", 25), them("A few mysteries", 200),
            me("Nice, any favorite author?", 210), them("Not really sure", 600),
        )
        val report = MomentumAnalyzer.analyze(chat, now = t0.plusSeconds(610 * 60))
        assertEquals(ReplyTrend.SLOWING_DOWN, report.timing.themTrend)
        assertEquals(ConversationStage.GETTING_TO_KNOW, report.stage.stage)
        assertTrue(StageEvidence.TIMING_SLOWING_DOWN in report.stage.evidence)
    }

    // ---- 5. Next step recommendations ----

    @Test fun lowQuestionBalanceSuggestsAskingAQuestion() {
        val chat = listOf(
            them("What do you do for fun?"),
            me("Mostly cycling and cooking."),
            them("Favorite thing to cook?"),
            me("Handmade pasta on Sundays."),
            them("That sounds awesome, any signature sauce?"),
            me("Usually a slow-simmered basil tomato sauce."),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertTrue(report.nextSteps.any { it.step == NextStep.ASK_A_QUESTION })
    }

    @Test fun highQuestionBalanceSuggestsSharingSomething() {
        val chat = listOf(
            me("Where did you grow up?"),
            them("Up north near the lakes."),
            me("What do you like to do on weekends?"),
            them("Mostly reading and concerts."),
            me("What was the last concert you saw?"),
            them("An indie folk band last month."),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertTrue(report.nextSteps.any { it.step == NextStep.SHARE_SOMETHING })
    }

    @Test fun doubleTextingDuringGettingToKnowSuggestsGiveSpace() {
        val chat = listOf(
            me("Hey!"),
            them("Hi!"),
            me("How was your trip?"),
            them("Super fun!"),
            me("Glad to hear it!"),
            me("Did you take many photos?"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertTrue(report.nextSteps.any { it.step == NextStep.GIVE_SPACE })
    }

    @Test fun nextStepsAreDeduplicated() {
        val chat = listOf(
            me("Hey!"),
            them("Hi! Want to grab drinks Friday?"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(report.nextSteps.map { it.step }.distinct(), report.nextSteps.map { it.step })
    }

    @Test fun unansweredQuestionCombinesWithConfirmPlanWhenPlanning() {
        val chat = listOf(
            me("I'd love to try that taco spot."),
            them("Same! Does Friday at 7pm work for you?"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        val steps = report.nextSteps.map { it.step }
        assertTrue(NextStep.ANSWER_THEIR_QUESTION in steps)
        assertTrue(NextStep.CONFIRM_THE_PLAN in steps)
    }

    @Test fun newMatchWithDoubleTextSuggestsGiveSpace() {
        val chat = listOf(me("Hey!"), me("Loved your profile"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.NEW_MATCH, report.stage.stage)
        assertTrue(report.nextSteps.any { it.step == NextStep.GIVE_SPACE })
    }

    @Test fun newMatchWaitingOnMeSuggestsAnsweringAndWarmUp() {
        val chat = listOf(them("Hey! How is your week going?"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.NEW_MATCH, report.stage.stage)
        assertEquals(NextStep.ANSWER_THEIR_QUESTION, report.nextSteps.first().step)
    }

    @Test fun slowingDownWhenMeSentLastMessageSuggestsCheckInLaterWithDelay() {
        val chat = listOf(
            me("1", 0), them("a", 5),
            me("2", 10), them("b", 15),
            me("3", 20), them("c", 180),
            me("4", 190), them("d", 500),
            me("5", 510),
        )
        val report = MomentumAnalyzer.analyze(chat, now = t0.plusSeconds(520 * 60))
        val checkIn = report.nextSteps.firstOrNull { it.step == NextStep.CHECK_IN_LATER }
        assertNotNull(checkIn)
        assertEquals(Duration.ofHours(24), checkIn!!.suggestedDelay)
    }

    @Test fun afterDateAllowsSuggestingNextDateWhenNotDoubleTexting() {
        val chat = listOf(me("Had a great time tonight!"), them("Me too, it was lovely meeting you!"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.AFTER_DATE, report.stage.stage)
        assertTrue(report.nextSteps.any { it.step == NextStep.SUGGEST_A_DATE })
    }

    @Test fun confidenceAlwaysStaysWithinZeroToOne() {
        val chats = listOf(
            emptyList(),
            listOf(me("Hi")),
            listOf(me("Want coffee Friday?"), them("Sure at 9am")),
            listOf(them("Thanks for tonight!")),
        )
        for (chat in chats) {
            val report = MomentumAnalyzer.analyze(chat)
            assertTrue(report.stage.confidence in 0.0..1.0)
        }
    }

    // ---- 6. Respect, anti-manipulation & privacy ----

    @Test fun noNextStepOrExplanationMatchesBannedManipulativeTactics() {
        val bannedPatterns = listOf(
            "hard to get",
            "jealous",
            "waiting game",
            "ignore them",
            "ignore her",
            "ignore him",
            "make them wait",
            "look busy",
            "guilt",
            "pressure",
            "manipulat",
            "needy",
            "desperate",
            "ghost",
            "play games",
            "scarcity",
            "neg",
            "they definitely",
            "they hate",
            "they love you",
            "they lost interest",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }

        for (step in NextStep.entries) {
            for (pattern in bannedPatterns) {
                assertFalse("NextStep $step matched banned '${pattern.pattern}'", pattern.containsMatchIn(step.name))
            }
        }
        for (reason in NextStepReason.entries) {
            for (pattern in bannedPatterns) {
                assertFalse(
                    "Reason $reason ('${reason.explanation}') matched banned '${pattern.pattern}'",
                    pattern.containsMatchIn(reason.explanation) || pattern.containsMatchIn(reason.name),
                )
            }
        }
    }

    @Test fun everyExplanationTreatsIntentionsAsPossibilities() {
        for (reason in NextStepReason.entries) {
            val lower = reason.explanation.lowercase()
            assertTrue(
                "Explanation for $reason should use tentative wording ('might' or 'could'): ${reason.explanation}",
                "might" in lower || "could" in lower,
            )
            assertFalse("Explanation must not state certainty about feelings", "they feel" in lower)
            assertFalse("Explanation must not state certainty about feelings", "they are ignoring" in lower)
        }
    }

    @Test fun chatMessageAndReportToStringNeverRevealPersonalText() {
        val secretName = "Ottoline"
        val secretPlace = "Larch Terrace"
        val msg = them("Hey $secretName, meet at $secretPlace?")
        val report = MomentumAnalyzer.analyze(listOf(msg), now = t0)

        for (s in listOf(msg.toString(), report.toString(), report.balance.toString(), report.stage.toString(), report.nextSteps.toString())) {
            assertFalse("Leaked name in: $s", s.contains(secretName))
            assertFalse("Leaked place in: $s", s.contains(secretPlace))
        }
    }

    @Test fun deterministicAcrossRepeatedRuns() {
        val chat = listOf(
            me("Hey! Loved your photo.", 0),
            them("Thanks! Do you travel much?", 10),
            me("Whenever I can.", 15),
            them("Same here, planning anything soon?", 30),
        )
        val first = MomentumAnalyzer.analyze(chat, now = t0.plusSeconds(3600))
        val second = MomentumAnalyzer.analyze(chat, now = t0.plusSeconds(3600))
        assertEquals(first, second)
    }

    @Test fun unbalancedHighMeShareDoesNotTriggerReadyToAskOut() {
        val chat = listOf(
            me("One"), me("Two"), me("Three"),
            them("Ok"),
            me("Four"), me("Five"), me("Six"),
            them("Cool"),
            me("Seven"), me("Eight"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertTrue(report.balance.meMessageShare > 0.70)
        assertFalse(report.stage.stage == ConversationStage.READY_TO_ASK_OUT)
    }

    @Test fun singleSideOnlyChatStaysNewMatch() {
        val chat = listOf(me("Hey"), me("How is it going?"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(ConversationStage.NEW_MATCH, report.stage.stage)
        assertEquals(1.0, report.balance.meMessageShare, 1e-6)
        assertEquals(0.0, report.balance.themMessageShare, 1e-6)
    }

    @Test fun allThemMessagesHaveZeroConsecutiveMe() {
        val chat = listOf(them("Hey!"), them("Are you into jazz?"), them("There is a show Friday"))
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(0, report.balance.consecutiveMeMessagesWithoutReply)
        assertTrue(report.balance.unansweredQuestionFromThem)
    }

    @Test fun burstFromOneSideAnchorsReplyTimeToLatestMessageBeforeSwitch() {
        val chat = listOf(
            me("First thought", 0),
            me("Second thought", 10),
            them("Reply 1", 20), // 10m after me's latest message
            me("Next", 30),
            them("Reply 2", 50), // 20m after me's message
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(Duration.ofMinutes(15), report.timing.themMedianReplyTime)
    }

    @Test fun multiWordAndPunctuatedQuestionsDetectedReliably() {
        val chat = listOf(
            me("wyd tonight"),
            them("Not much, wbu"),
            me("Thinking about tacos, are you hungry"),
            them("Always!"),
        )
        val report = MomentumAnalyzer.analyze(chat)
        assertEquals(2, report.balance.meQuestionCount)
        assertEquals(1, report.balance.themQuestionCount)
    }
}
