package app.parlance.core.followups

import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.ConversationStage
import app.parlance.core.momentum.Sender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Unit tests for [FollowUpPlanner]. All conversations and IDs are invented TEST DATA.
 */
class FollowUpPlannerTest {

    private val chicago: ZoneId = ZoneId.of("America/Chicago")
    private val newYork: ZoneId = ZoneId.of("America/New_York")
    private val tokyo: ZoneId = ZoneId.of("Asia/Tokyo")
    private val utc: ZoneId = ZoneId.of("UTC")

    // TEST DATA reference clock: Wednesday 2026-12-16 14:00 America/Chicago
    private val refNow: ZonedDateTime = ZonedDateTime.of(2026, 12, 16, 14, 0, 0, 0, chicago)

    private fun msg(sender: Sender, text: String, hoursAgo: Long? = null, base: ZonedDateTime = refNow): ChatMessage =
        ChatMessage(
            sender = sender,
            text = text,
            timestamp = hoursAgo?.let { base.toInstant().minus(Duration.ofHours(it)) },
        )

    // -------------------------------------------------------------------------
    // 1. Group classification
    // -------------------------------------------------------------------------

    @Test
    fun emptyInputReturnsEmptyGroupsAndNoSuggestions() {
        val plan = FollowUpPlanner.build(emptyList(), refNow)
        assertEquals(0, plan.suggestedFollowUps.size)
        assertEquals(0, plan.snoozedCount)
        for (group in FollowUpGroup.entries) {
            assertTrue(plan.entriesFor(group).isEmpty())
        }
    }

    @Test
    fun threadWithOnlyUnknownMessagesIsIgnored() {
        val thread = ConversationThread(
            personId = "p-test-unknown",
            messages = listOf(msg(Sender.UNKNOWN, "TEST DATA system banner", hoursAgo = 1)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        assertEquals(0, plan.groups.values.sumOf { it.size })
        assertTrue(plan.suggestedFollowUps.isEmpty())
    }

    @Test
    fun theirQuestionGoesToYourTurnWithUnansweredQuestionReason() {
        val thread = ConversationThread(
            personId = "p-test-1",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Hey! How is your week going?", hoursAgo = 4),
                msg(Sender.THEM, "TEST DATA Pretty good! What kind of music do you like?", hoursAgo = 2),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.YOUR_TURN).single()
        assertEquals("p-test-1", entry.personId)
        assertEquals(FollowUpReason.THEIR_QUESTION_UNANSWERED, entry.reason)
        assertTrue(entry.unansweredQuestion)
        assertTrue(entry.shouldSuggestFollowUp)
        assertEquals(Duration.ofHours(2), entry.waitingDuration)
        assertEquals(listOf("p-test-1"), plan.suggestedFollowUps.map { it.personId })
    }

    @Test
    fun theirStatementWithoutQuestionGoesToYourTurnWithTheyWroteLast() {
        val thread = ConversationThread(
            personId = "p-test-2",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Hope your hike was fun!", hoursAgo = 5),
                msg(Sender.THEM, "TEST DATA It was awesome, the trail views were great.", hoursAgo = 1),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.YOUR_TURN).single()
        assertEquals(FollowUpReason.THEY_WROTE_LAST, entry.reason)
        assertFalse(entry.unansweredQuestion)
        assertTrue(entry.shouldSuggestFollowUp)
    }

    @Test
    fun afterDateMessageFromThemGetsAfterDateFollowUpReason() {
        val thread = ConversationThread(
            personId = "p-test-after",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Glad we met up!", hoursAgo = 10),
                msg(Sender.THEM, "TEST DATA Had a great time tonight, made it home safe.", hoursAgo = 6),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.YOUR_TURN).single()
        assertEquals(ConversationStage.AFTER_DATE, entry.stage)
        assertEquals(FollowUpReason.AFTER_DATE_FOLLOW_UP, entry.reason)
        assertTrue(entry.shouldSuggestFollowUp)
    }

    @Test
    fun activePlanGoesToPlannedGroup() {
        val thread = ConversationThread(
            personId = "p-test-plan",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Want to grab coffee Friday at 5pm?", hoursAgo = 3),
                msg(Sender.ME, "TEST DATA Sounds like a plan, see you Friday!", hoursAgo = 1),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.PLANNED).single()
        assertEquals(ConversationStage.PLANNING, entry.stage)
        assertEquals(FollowUpReason.PLAN_TO_CONFIRM, entry.reason)
        assertTrue(entry.shouldSuggestFollowUp)
    }

    @Test
    fun singleUnansweredMeMessageGoesToWaitingOnThemAndIsNotSuggested() {
        val thread = ConversationThread(
            personId = "p-test-wait",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Just got back from the museum.", hoursAgo = 6),
                msg(Sender.ME, "TEST DATA Nice! Which exhibit was your favorite?", hoursAgo = 3),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.WAITING_ON_THEM).single()
        assertEquals(FollowUpReason.WAITING_FOR_THEIR_REPLY, entry.reason)
        assertFalse(entry.shouldSuggestFollowUp)
        assertNotNull(entry.checkInLaterAt)
        assertTrue(plan.suggestedFollowUps.isEmpty())
    }

    @Test
    fun recentReplyByMeAfterLongGapStaysInWaitingOnThemNotGoneQuiet() {
        val thread = ConversationThread(
            personId = "p-test-recent-reply",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Sorry for the busy week!", hoursAgo = 80),
                msg(Sender.ME, "TEST DATA No worries at all, hope things slowed down.", hoursAgo = 2),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        assertEquals(1, plan.entriesFor(FollowUpGroup.WAITING_ON_THEM).size)
        assertTrue(plan.entriesFor(FollowUpGroup.GONE_QUIET).isEmpty())
    }

    @Test
    fun seventyTwoHoursOfSilenceFromThemGoesToGoneQuiet() {
        val thread = ConversationThread(
            personId = "p-test-quiet-them",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Hey there!", hoursAgo = 80),
                msg(Sender.THEM, "TEST DATA Hey, nice to match with you.", hoursAgo = 72),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.GONE_QUIET).single()
        assertEquals(FollowUpReason.QUIET_CHECK_IN, entry.reason)
        assertTrue(entry.shouldSuggestFollowUp)
        assertEquals(Duration.ofHours(72), entry.waitingDuration)
    }

    @Test
    fun seventyTwoHoursOfSilenceAfterSingleMeMessageGoesToGoneQuietAndAllowsGentleCheckIn() {
        val thread = ConversationThread(
            personId = "p-test-quiet-me-once",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA I love baking sourdough on weekends.", hoursAgo = 85),
                msg(Sender.ME, "TEST DATA That sounds amazing, what is your favorite loaf?", hoursAgo = 75),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.GONE_QUIET).single()
        assertEquals(FollowUpReason.QUIET_CHECK_IN, entry.reason)
        assertTrue(entry.shouldSuggestFollowUp)
        assertNotNull(entry.checkInLaterAt)
    }

    @Test
    fun seventyOneHoursSilenceIsNotYetGoneQuiet() {
        val thread = ConversationThread(
            personId = "p-test-71h",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Still figuring out my weekend.", hoursAgo = 71),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        assertEquals(1, plan.entriesFor(FollowUpGroup.YOUR_TURN).size)
        assertTrue(plan.entriesFor(FollowUpGroup.GONE_QUIET).isEmpty())
    }

    @Test
    fun stalePlanOlderThan72HoursMovesToGoneQuiet() {
        val thread = ConversationThread(
            personId = "p-test-old-plan",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Want to get coffee Friday at 6pm?", hoursAgo = 90),
                msg(Sender.ME, "TEST DATA Sure, sounds great!", hoursAgo = 88),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        assertEquals(1, plan.entriesFor(FollowUpGroup.GONE_QUIET).size)
        assertTrue(plan.entriesFor(FollowUpGroup.PLANNED).isEmpty())
    }

    @Test
    fun messagesWithoutTimestampsStillGroupCleanly() {
        val thread = ConversationThread(
            personId = "p-test-notime",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Hi there!", hoursAgo = null),
                msg(Sender.THEM, "TEST DATA Hey! What are you reading lately?", hoursAgo = null),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.YOUR_TURN).single()
        assertNull(entry.waitingDuration)
        assertTrue(entry.unansweredQuestion)
        assertTrue(entry.shouldSuggestFollowUp)
    }

    @Test
    fun futureTimestampClampsWaitingDurationToZero() {
        val futureInstant = refNow.toInstant().plus(Duration.ofMinutes(30))
        val thread = ConversationThread(
            personId = "p-test-future",
            messages = listOf(ChatMessage(Sender.THEM, "TEST DATA Hey there!", futureInstant)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.YOUR_TURN).single()
        assertEquals(Duration.ZERO, entry.waitingDuration)
    }

    // -------------------------------------------------------------------------
    // 2. Priority sorting & tie-breaks within groups
    // -------------------------------------------------------------------------

    @Test
    fun unansweredQuestionRanksAboveStatementInYourTurn() {
        val statementLonger = ConversationThread(
            personId = "p-test-a",
            messages = listOf(msg(Sender.THEM, "TEST DATA That cafe looks nice.", hoursAgo = 20)),
        )
        val questionShorter = ConversationThread(
            personId = "p-test-z",
            messages = listOf(msg(Sender.THEM, "TEST DATA Have you tried the new ramen spot?", hoursAgo = 1)),
        )
        val plan = FollowUpPlanner.build(listOf(statementLonger, questionShorter), refNow)
        assertEquals(listOf("p-test-z", "p-test-a"), plan.entriesFor(FollowUpGroup.YOUR_TURN).map { it.personId })
    }

    @Test
    fun stagePriorityRanksAfterDateAboveNewMatchWhenQuestionStatusTies() {
        val newMatch = ConversationThread(
            personId = "p-test-new",
            messages = listOf(msg(Sender.THEM, "TEST DATA Nice to match with you.", hoursAgo = 12)),
        )
        val afterDate = ConversationThread(
            personId = "p-test-after",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Thanks for dinner!", hoursAgo = 5),
                msg(Sender.THEM, "TEST DATA Had a great time tonight, made it home safe.", hoursAgo = 2),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(newMatch, afterDate), refNow)
        assertEquals(listOf("p-test-after", "p-test-new"), plan.entriesFor(FollowUpGroup.YOUR_TURN).map { it.personId })
    }

    @Test
    fun readyToAskOutRanksAboveGettingToKnowAndNewMatch() {
        val readyThread = ConversationThread(
            personId = "p-test-ready",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Hey! Love your hiking photos, where was that trail?", hoursAgo = 20),
                msg(Sender.THEM, "TEST DATA Thanks! That was up near the ridge last autumn.", hoursAgo = 18),
                msg(Sender.ME, "TEST DATA The colors up there are unbeatable. Do you go often?", hoursAgo = 16),
                msg(Sender.THEM, "TEST DATA Almost every weekend when the weather holds up.", hoursAgo = 14),
                msg(Sender.ME, "TEST DATA Same here, I also like checking out small trail towns.", hoursAgo = 12),
                msg(Sender.THEM, "TEST DATA Oh nice, any favorite bakery stops along the way?", hoursAgo = 10),
                msg(Sender.ME, "TEST DATA There is a great maple scone place by the river.", hoursAgo = 8),
                msg(Sender.THEM, "TEST DATA That sounds delicious, I am definitely adding it to my list.", hoursAgo = 6),
            ),
        )
        val newMatchThread = ConversationThread(
            personId = "p-test-early",
            messages = listOf(msg(Sender.THEM, "TEST DATA Hey there, cool profile.", hoursAgo = 10)),
        )
        val plan = FollowUpPlanner.build(listOf(newMatchThread, readyThread), refNow)
        val entries = plan.entriesFor(FollowUpGroup.YOUR_TURN)
        assertEquals(ConversationStage.READY_TO_ASK_OUT, entries[0].stage)
        assertEquals(listOf("p-test-ready", "p-test-early"), entries.map { it.personId })
    }

    @Test
    fun longerWaitRanksHigherWithinYourTurnWhenQuestionAndStageTie() {
        val waited2h = ConversationThread(
            personId = "p-test-short",
            messages = listOf(msg(Sender.THEM, "TEST DATA What are you up to?", hoursAgo = 2)),
        )
        val waited15h = ConversationThread(
            personId = "p-test-long",
            messages = listOf(msg(Sender.THEM, "TEST DATA What are you reading?", hoursAgo = 15)),
        )
        val plan = FollowUpPlanner.build(listOf(waited2h, waited15h), refNow)
        assertEquals(listOf("p-test-long", "p-test-short"), plan.entriesFor(FollowUpGroup.YOUR_TURN).map { it.personId })
    }

    @Test
    fun identicalPriorityTiesBreakByPersonIdDeterministically() {
        val b = ConversationThread(
            personId = "p-test-b",
            messages = listOf(msg(Sender.THEM, "TEST DATA How is your day?", hoursAgo = 4)),
        )
        val a = ConversationThread(
            personId = "p-test-a",
            messages = listOf(msg(Sender.THEM, "TEST DATA How is your week?", hoursAgo = 4)),
        )
        val c = ConversationThread(
            personId = "p-test-c",
            messages = listOf(msg(Sender.THEM, "TEST DATA How is work?", hoursAgo = 4)),
        )
        val plan1 = FollowUpPlanner.build(listOf(b, c, a), refNow)
        val plan2 = FollowUpPlanner.build(listOf(c, a, b), refNow)
        val expected = listOf("p-test-a", "p-test-b", "p-test-c")
        assertEquals(expected, plan1.entriesFor(FollowUpGroup.YOUR_TURN).map { it.personId })
        assertEquals(expected, plan2.entriesFor(FollowUpGroup.YOUR_TURN).map { it.personId })
    }

    @Test
    fun goneQuietSortsSuggestableBeforeDoubleTextedAndFresherQuietBeforeAncient() {
        val ancient = ConversationThread(
            personId = "p-test-ancient",
            messages = listOf(msg(Sender.THEM, "TEST DATA Hope you have a good week.", hoursAgo = 300)),
        )
        val fresher = ConversationThread(
            personId = "p-test-fresher",
            messages = listOf(msg(Sender.THEM, "TEST DATA Hope you have a good week.", hoursAgo = 80)),
        )
        val doubleTextedQuiet = ConversationThread(
            personId = "p-test-dt",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Hey!", hoursAgo = 120),
                msg(Sender.ME, "TEST DATA Hey! How is your week?", hoursAgo = 110),
                msg(Sender.ME, "TEST DATA Just checking in!", hoursAgo = 90),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(doubleTextedQuiet, ancient, fresher), refNow)
        assertEquals(
            listOf("p-test-fresher", "p-test-ancient", "p-test-dt"),
            plan.entriesFor(FollowUpGroup.GONE_QUIET).map { it.personId },
        )
    }

    @Test
    fun suggestedFollowUpsPrioritizeYourTurnThenPlannedThenGoneQuiet() {
        val quiet = ConversationThread(
            personId = "p-test-quiet",
            messages = listOf(msg(Sender.THEM, "TEST DATA Nice chatting.", hoursAgo = 90)),
        )
        val planned = ConversationThread(
            personId = "p-test-planned",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Coffee Friday at 4pm?", hoursAgo = 4),
                msg(Sender.ME, "TEST DATA Works for me!", hoursAgo = 2),
            ),
        )
        val yourTurn = ConversationThread(
            personId = "p-test-turn",
            messages = listOf(msg(Sender.THEM, "TEST DATA What movie did you pick?", hoursAgo = 1)),
        )
        val plan = FollowUpPlanner.build(listOf(quiet, planned, yourTurn), refNow)
        assertEquals(
            listOf("p-test-turn", "p-test-planned", "p-test-quiet"),
            plan.suggestedFollowUps.map { it.personId },
        )
    }

    // -------------------------------------------------------------------------
    // 3. Snooze rules
    // -------------------------------------------------------------------------

    @Test
    fun snoozedThreadInFutureIsHiddenAndCounted() {
        val snoozed = ConversationThread(
            personId = "p-test-snooze",
            messages = listOf(msg(Sender.THEM, "TEST DATA Are you free tonight?", hoursAgo = 1)),
            snoozedUntil = refNow.toInstant().plus(Duration.ofMinutes(1)),
        )
        val active = ConversationThread(
            personId = "p-test-active",
            messages = listOf(msg(Sender.THEM, "TEST DATA Hey there!", hoursAgo = 2)),
        )
        val plan = FollowUpPlanner.build(listOf(snoozed, active), refNow)
        assertEquals(1, plan.snoozedCount)
        assertEquals(listOf("p-test-active"), plan.entriesFor(FollowUpGroup.YOUR_TURN).map { it.personId })
        assertEquals(listOf("p-test-active"), plan.suggestedFollowUps.map { it.personId })
    }

    @Test
    fun snoozeExpiringExactlyAtNowIsVisible() {
        val thread = ConversationThread(
            personId = "p-test-exact",
            messages = listOf(msg(Sender.THEM, "TEST DATA Hey! Still on for trivia?", hoursAgo = 3)),
            snoozedUntil = refNow.toInstant(),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        assertEquals(0, plan.snoozedCount)
        assertEquals(listOf("p-test-exact"), plan.entriesFor(FollowUpGroup.YOUR_TURN).map { it.personId })
    }

    @Test
    fun expiredSnoozeInPastIsVisible() {
        val thread = ConversationThread(
            personId = "p-test-past-snooze",
            messages = listOf(msg(Sender.THEM, "TEST DATA How did your presentation go?", hoursAgo = 5)),
            snoozedUntil = refNow.toInstant().minus(Duration.ofHours(2)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        assertEquals(0, plan.snoozedCount)
        assertEquals(1, plan.suggestedFollowUps.size)
    }

    @Test
    fun allThreadsSnoozedProducesZeroEntriesAndAccurateSnoozedCount() {
        val threads = (1..3).map { i ->
            ConversationThread(
                personId = "p-test-s$i",
                messages = listOf(msg(Sender.THEM, "TEST DATA Hi $i?", hoursAgo = 1)),
                snoozedUntil = refNow.toInstant().plus(Duration.ofHours(4)),
            )
        }
        val plan = FollowUpPlanner.build(threads, refNow)
        assertEquals(3, plan.snoozedCount)
        assertTrue(plan.suggestedFollowUps.isEmpty())
        assertEquals(0, plan.groups.values.sumOf { it.size })
    }

    // -------------------------------------------------------------------------
    // 4. Daily suggestion limits
    // -------------------------------------------------------------------------

    @Test
    fun defaultDailyLimitCapsSuggestionsAtFiveWhileKeepingAllGrouped() {
        val threads = (1..8).map { i ->
            ConversationThread(
                personId = "p-test-$i",
                messages = listOf(msg(Sender.THEM, "TEST DATA Question number $i?", hoursAgo = i.toLong())),
            )
        }
        val plan = FollowUpPlanner.build(threads, refNow)
        assertEquals(8, plan.entriesFor(FollowUpGroup.YOUR_TURN).size)
        assertEquals(FollowUpPlanner.DEFAULT_DAILY_SUGGESTION_LIMIT, plan.suggestedFollowUps.size)
        assertEquals(5, plan.suggestedFollowUps.size)
        // Highest-priority (longest-waiting) 5 are chosen
        assertEquals(
            listOf("p-test-8", "p-test-7", "p-test-6", "p-test-5", "p-test-4"),
            plan.suggestedFollowUps.map { it.personId },
        )
    }

    @Test
    fun customDailySuggestionLimitIsRespected() {
        val threads = (1..6).map { i ->
            ConversationThread(
                personId = "p-test-c$i",
                messages = listOf(msg(Sender.THEM, "TEST DATA Hello $i?", hoursAgo = i.toLong())),
            )
        }
        val plan = FollowUpPlanner.build(threads, refNow, dailySuggestionLimit = 2)
        assertEquals(2, plan.suggestedFollowUps.size)
        assertEquals(listOf("p-test-c6", "p-test-c5"), plan.suggestedFollowUps.map { it.personId })
    }

    @Test
    fun alreadySuggestedTodayReducesRemainingSuggestions() {
        val threads = (1..6).map { i ->
            ConversationThread(
                personId = "p-test-q$i",
                messages = listOf(msg(Sender.THEM, "TEST DATA Hey $i?", hoursAgo = i.toLong())),
            )
        }
        val plan = FollowUpPlanner.build(threads, refNow, dailySuggestionLimit = 5, alreadySuggestedToday = 3)
        assertEquals(2, plan.suggestedFollowUps.size)
    }

    @Test
    fun alreadySuggestedTodayAtOrAboveLimitYieldsZeroSuggestions() {
        val threads = listOf(
            ConversationThread(
                personId = "p-test-cap",
                messages = listOf(msg(Sender.THEM, "TEST DATA What do you think?", hoursAgo = 2)),
            ),
        )
        val atLimit = FollowUpPlanner.build(threads, refNow, dailySuggestionLimit = 5, alreadySuggestedToday = 5)
        val overLimit = FollowUpPlanner.build(threads, refNow, dailySuggestionLimit = 5, alreadySuggestedToday = 9)
        assertTrue(atLimit.suggestedFollowUps.isEmpty())
        assertTrue(overLimit.suggestedFollowUps.isEmpty())
        assertEquals(1, atLimit.entriesFor(FollowUpGroup.YOUR_TURN).size)
    }

    @Test
    fun zeroDailyLimitYieldsZeroSuggestions() {
        val threads = listOf(
            ConversationThread(
                personId = "p-test-zero",
                messages = listOf(msg(Sender.THEM, "TEST DATA Hey!", hoursAgo = 1)),
            ),
        )
        val plan = FollowUpPlanner.build(threads, refNow, dailySuggestionLimit = 0)
        assertTrue(plan.suggestedFollowUps.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 5. Strict double-text protection
    // -------------------------------------------------------------------------

    @Test
    fun neverSuggestsMessagingAfterTwoConsecutiveUnansweredMeMessagesInActiveChat() {
        val thread = ConversationThread(
            personId = "p-test-dt-active",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Sounds fun!", hoursAgo = 10),
                msg(Sender.ME, "TEST DATA Great, what neighborhood works best?", hoursAgo = 6),
                msg(Sender.ME, "TEST DATA Also open to downtown if that is easier.", hoursAgo = 2),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.WAITING_ON_THEM).single()
        assertEquals(FollowUpReason.GIVE_SPACE_AFTER_DOUBLE_TEXT, entry.reason)
        assertFalse(entry.shouldSuggestFollowUp)
        assertNull(entry.checkInLaterAt)
        assertTrue(plan.suggestedFollowUps.isEmpty())
    }

    @Test
    fun neverSuggestsMessagingAfterTwoConsecutiveUnansweredMeMessagesEvenWhenGoneQuiet() {
        val thread = ConversationThread(
            personId = "p-test-dt-quiet",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA I had a busy weekend.", hoursAgo = 150),
                msg(Sender.ME, "TEST DATA Hope you got some rest!", hoursAgo = 140),
                msg(Sender.ME, "TEST DATA How is this week looking?", hoursAgo = 100),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.GONE_QUIET).single()
        assertEquals(FollowUpReason.GIVE_SPACE_AFTER_DOUBLE_TEXT, entry.reason)
        assertFalse(entry.shouldSuggestFollowUp)
        assertNull(entry.checkInLaterAt)
        assertTrue(plan.suggestedFollowUps.isEmpty())
    }

    @Test
    fun neverSuggestsMessagingAfterTwoConsecutiveUnansweredMeMessagesEvenWhenPlanned() {
        val thread = ConversationThread(
            personId = "p-test-dt-planned",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Maybe coffee Friday?", hoursAgo = 12),
                msg(Sender.ME, "TEST DATA Friday at 5pm works for me!", hoursAgo = 8),
                msg(Sender.ME, "TEST DATA Let me know if the cafe on Main Street is good.", hoursAgo = 4),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.PLANNED).single()
        assertEquals(FollowUpReason.GIVE_SPACE_AFTER_DOUBLE_TEXT, entry.reason)
        assertFalse(entry.shouldSuggestFollowUp)
        assertNull(entry.checkInLaterAt)
        assertTrue(plan.suggestedFollowUps.isEmpty())
    }

    @Test
    fun neverSuggestsMessagingAfterThreeOrMoreUnansweredMeMessagesWithUnknownBetween() {
        val thread = ConversationThread(
            personId = "p-test-dt-three",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Hey!", hoursAgo = 60),
                msg(Sender.ME, "TEST DATA Hey, how was your trip?", hoursAgo = 50),
                msg(Sender.UNKNOWN, "TEST DATA Tuesday", hoursAgo = 40),
                msg(Sender.ME, "TEST DATA Did you get to visit the coast?", hoursAgo = 30),
                msg(Sender.ME, "TEST DATA Hope it went well!", hoursAgo = 26),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.GONE_QUIET).single()
        assertEquals(FollowUpReason.GIVE_SPACE_AFTER_DOUBLE_TEXT, entry.reason)
        assertFalse(entry.shouldSuggestFollowUp)
        assertNull(entry.checkInLaterAt)
        assertTrue(plan.suggestedFollowUps.isEmpty())
    }

    @Test
    fun earlierDoubleTextResetsOnceTheyReply() {
        val thread = ConversationThread(
            personId = "p-test-dt-recovered",
            messages = listOf(
                msg(Sender.ME, "TEST DATA Hey there!", hoursAgo = 24),
                msg(Sender.ME, "TEST DATA Love the photo of your dog.", hoursAgo = 23),
                msg(Sender.THEM, "TEST DATA Aw thanks! His name is Biscuit. Do you have pets?", hoursAgo = 2),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.YOUR_TURN).single()
        assertEquals(FollowUpReason.THEIR_QUESTION_UNANSWERED, entry.reason)
        assertTrue(entry.shouldSuggestFollowUp)
        assertNotNull(entry.checkInLaterAt)
        assertEquals(listOf("p-test-dt-recovered"), plan.suggestedFollowUps.map { it.personId })
    }

    @Test
    fun doubleTextedThreadsAcrossManyHoursNeverLeakIntoSuggestedFollowUps() {
        val hours = listOf(1L, 12L, 36L, 72L, 168L, 500L)
        val threads = hours.mapIndexed { idx, h ->
            ConversationThread(
                personId = "p-test-never-$idx",
                messages = listOf(
                    msg(Sender.THEM, "TEST DATA Hi!", hoursAgo = h + 5),
                    msg(Sender.ME, "TEST DATA Hey there, how is your week?", hoursAgo = h + 2),
                    msg(Sender.ME, "TEST DATA Would love to catch up.", hoursAgo = h),
                ),
            )
        }
        val plan = FollowUpPlanner.build(threads, refNow, dailySuggestionLimit = 20)
        assertTrue(plan.suggestedFollowUps.isEmpty())
        val allEntries = plan.groups.values.flatten()
        assertEquals(hours.size, allEntries.size)
        assertTrue(allEntries.all { !it.shouldSuggestFollowUp && it.checkInLaterAt == null })
    }

    // -------------------------------------------------------------------------
    // 6. Time zones & daytime CHECK_IN_LATER snapping
    // -------------------------------------------------------------------------

    @Test
    fun checkInLaterPreservesCallerTimeZoneAcrossMultipleZones() {
        val zones = listOf(chicago, newYork, utc, tokyo)
        for (zone in zones) {
            val now = ZonedDateTime.of(2026, 12, 16, 13, 30, 0, 0, zone)
            val thread = ConversationThread(
                personId = "p-test-tz",
                messages = listOf(msg(Sender.THEM, "TEST DATA What do you think?", hoursAgo = 2, base = now)),
            )
            val plan = FollowUpPlanner.build(listOf(thread), now)
            val checkIn = plan.entriesFor(FollowUpGroup.YOUR_TURN).single().checkInLaterAt
            assertNotNull(checkIn)
            assertEquals(zone, checkIn!!.zone)
            assertEquals(now, checkIn)
        }
    }

    @Test
    fun earlyMorningSnapsForwardToNineAmSameDay() {
        val early = ZonedDateTime.of(2026, 12, 16, 5, 15, 0, 0, chicago)
        val thread = ConversationThread(
            personId = "p-test-early",
            messages = listOf(msg(Sender.THEM, "TEST DATA Morning!", hoursAgo = 1, base = early)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), early)
        val checkIn = plan.entriesFor(FollowUpGroup.YOUR_TURN).single().checkInLaterAt
        assertEquals(ZonedDateTime.of(2026, 12, 16, 9, 0, 0, 0, chicago), checkIn)
    }

    @Test
    fun lateNightSnapsForwardToNineAmNextDay() {
        val late = ZonedDateTime.of(2026, 12, 16, 22, 45, 0, 0, newYork)
        val thread = ConversationThread(
            personId = "p-test-late",
            messages = listOf(msg(Sender.THEM, "TEST DATA Still awake?", hoursAgo = 1, base = late)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), late)
        val checkIn = plan.entriesFor(FollowUpGroup.YOUR_TURN).single().checkInLaterAt
        assertEquals(ZonedDateTime.of(2026, 12, 17, 9, 0, 0, 0, newYork), checkIn)
    }

    @Test
    fun exactEightPmBoundarySnapsToNextMorningNineAm() {
        val eightPm = ZonedDateTime.of(2026, 12, 16, 20, 0, 0, 0, utc)
        val thread = ConversationThread(
            personId = "p-test-8pm",
            messages = listOf(msg(Sender.THEM, "TEST DATA Hey!", hoursAgo = 1, base = eightPm)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), eightPm)
        val checkIn = plan.entriesFor(FollowUpGroup.YOUR_TURN).single().checkInLaterAt
        assertEquals(ZonedDateTime.of(2026, 12, 17, 9, 0, 0, 0, utc), checkIn)
    }

    @Test
    fun plannedCheckInAddsFourHoursAndSnapsWhenPushedPastEvening() {
        val evening = ZonedDateTime.of(2026, 12, 16, 18, 0, 0, 0, chicago)
        val thread = ConversationThread(
            personId = "p-test-plan-snap",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Dinner tomorrow at 7pm?", hoursAgo = 2, base = evening),
                msg(Sender.ME, "TEST DATA Sounds great!", hoursAgo = 1, base = evening),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), evening)
        val checkIn = plan.entriesFor(FollowUpGroup.PLANNED).single().checkInLaterAt
        // 18:00 + 4h = 22:00 -> next day 09:00
        assertEquals(ZonedDateTime.of(2026, 12, 17, 9, 0, 0, 0, chicago), checkIn)
    }

    @Test
    fun waitingOnThemCheckInIs48HoursInDaytime() {
        val midday = ZonedDateTime.of(2026, 12, 16, 12, 0, 0, 0, tokyo)
        val thread = ConversationThread(
            personId = "p-test-wait-48",
            messages = listOf(
                msg(Sender.THEM, "TEST DATA Hey!", hoursAgo = 4, base = midday),
                msg(Sender.ME, "TEST DATA Hey, how is your week?", hoursAgo = 1, base = midday),
            ),
        )
        val plan = FollowUpPlanner.build(listOf(thread), midday)
        val checkIn = plan.entriesFor(FollowUpGroup.WAITING_ON_THEM).single().checkInLaterAt
        assertEquals(ZonedDateTime.of(2026, 12, 18, 12, 0, 0, 0, tokyo), checkIn)
    }

    @Test
    fun goneQuietCheckInIs24HoursInDaytime() {
        val morning = ZonedDateTime.of(2026, 12, 16, 10, 30, 0, 0, chicago)
        val thread = ConversationThread(
            personId = "p-test-quiet-24",
            messages = listOf(msg(Sender.THEM, "TEST DATA Nice talking with you.", hoursAgo = 90, base = morning)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), morning)
        val checkIn = plan.entriesFor(FollowUpGroup.GONE_QUIET).single().checkInLaterAt
        assertEquals(ZonedDateTime.of(2026, 12, 17, 10, 30, 0, 0, chicago), checkIn)
    }

    @Test
    fun dstSpringForwardStillProducesValidDaytimeLocalTime() {
        // US Central DST starts 2026-03-08 02:00 -> 03:00
        val beforeDst = ZonedDateTime.of(2026, 3, 7, 23, 0, 0, 0, chicago)
        val thread = ConversationThread(
            personId = "p-test-dst",
            messages = listOf(msg(Sender.THEM, "TEST DATA Goodnight!", hoursAgo = 1, base = beforeDst)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), beforeDst)
        val checkIn = plan.entriesFor(FollowUpGroup.YOUR_TURN).single().checkInLaterAt!!
        assertEquals(chicago, checkIn.zone)
        assertEquals(LocalTime.of(9, 0), checkIn.toLocalTime())
        assertEquals(8, checkIn.dayOfMonth)
    }

    @Test
    fun sameInstantInDifferentZonesProducesDifferentLocalCheckInHours() {
        // 2026-12-16T21:00:00Z = 15:00 Chicago (daytime), 06:00+1 Tokyo (snaps to 09:00)
        val instant = Instant.parse("2026-12-16T21:00:00Z")
        val nowChicago = instant.atZone(chicago)
        val nowTokyo = instant.atZone(tokyo)
        val thread = ConversationThread(
            personId = "p-test-same-instant",
            messages = listOf(ChatMessage(Sender.THEM, "TEST DATA Hello!", instant.minus(Duration.ofHours(1)))),
        )
        val planChicago = FollowUpPlanner.build(listOf(thread), nowChicago)
        val planTokyo = FollowUpPlanner.build(listOf(thread), nowTokyo)
        assertEquals(LocalTime.of(15, 0), planChicago.entriesFor(FollowUpGroup.YOUR_TURN).single().checkInLaterAt!!.toLocalTime())
        assertEquals(LocalTime.of(9, 0), planTokyo.entriesFor(FollowUpGroup.YOUR_TURN).single().checkInLaterAt!!.toLocalTime())
    }

    // -------------------------------------------------------------------------
    // 7. Validation, determinism & privacy
    // -------------------------------------------------------------------------

    @Test(expected = IllegalArgumentException::class)
    fun blankPersonIdThrows() {
        ConversationThread(personId = "   ", messages = emptyList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicatePersonIdsThrow() {
        val t1 = ConversationThread("p-test-dup", listOf(msg(Sender.THEM, "TEST DATA Hi", hoursAgo = 1)))
        val t2 = ConversationThread("p-test-dup", listOf(msg(Sender.THEM, "TEST DATA Hey", hoursAgo = 2)))
        FollowUpPlanner.build(listOf(t1, t2), refNow)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeDailySuggestionLimitThrows() {
        FollowUpPlanner.build(emptyList(), refNow, dailySuggestionLimit = -1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeAlreadySuggestedTodayThrows() {
        FollowUpPlanner.build(emptyList(), refNow, alreadySuggestedToday = -1)
    }

    @Test
    fun determinismAcrossShuffledInputOrders() {
        val threads = listOf(
            ConversationThread("p-test-01", listOf(msg(Sender.THEM, "TEST DATA Are you free?", hoursAgo = 5))),
            ConversationThread("p-test-02", listOf(msg(Sender.THEM, "TEST DATA Coffee Friday at 6pm?", hoursAgo = 3), msg(Sender.ME, "TEST DATA Sure!", hoursAgo = 1))),
            ConversationThread("p-test-03", listOf(msg(Sender.THEM, "TEST DATA Hey", hoursAgo = 6), msg(Sender.ME, "TEST DATA How are you?", hoursAgo = 2))),
            ConversationThread("p-test-04", listOf(msg(Sender.THEM, "TEST DATA Good chat.", hoursAgo = 90))),
            ConversationThread("p-test-05", listOf(msg(Sender.THEM, "TEST DATA Hi!", hoursAgo = 10), msg(Sender.ME, "TEST DATA Hey!", hoursAgo = 6), msg(Sender.ME, "TEST DATA Still around?", hoursAgo = 2))),
            ConversationThread("p-test-06", listOf(msg(Sender.THEM, "TEST DATA Snoozed chat?", hoursAgo = 1)), snoozedUntil = refNow.toInstant().plus(Duration.ofHours(3))),
        )
        val baseline = FollowUpPlanner.build(threads, refNow)
        val reversed = FollowUpPlanner.build(threads.reversed(), refNow)
        val rotated = FollowUpPlanner.build(threads.drop(2) + threads.take(2), refNow)
        assertEquals(baseline, reversed)
        assertEquals(baseline, rotated)
    }

    @Test
    fun toStringNeverLeaksPersonalMessageText() {
        val secretPhrase = "TEST DATA SECRET_PHOENIX_42"
        val thread = ConversationThread(
            personId = "p-test-privacy",
            messages = listOf(msg(Sender.THEM, secretPhrase, hoursAgo = 2)),
        )
        val plan = FollowUpPlanner.build(listOf(thread), refNow)
        val entry = plan.entriesFor(FollowUpGroup.YOUR_TURN).single()

        assertFalse(thread.toString().contains(secretPhrase))
        assertFalse(entry.toString().contains(secretPhrase))
        assertFalse(plan.toString().contains(secretPhrase))
    }
}
