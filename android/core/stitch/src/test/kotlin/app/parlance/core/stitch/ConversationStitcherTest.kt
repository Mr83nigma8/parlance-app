package app.parlance.core.stitch

import kotlin.random.Random
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. Every message is invented. */
class ConversationStitcherTest {
    private val me = StitchSender.ME
    private val them = StitchSender.THEM
    private val unknown = StitchSender.UNKNOWN

    /** An invented chat, oldest first, alternating senders. */
    private val chat = listOf(
        "Hey, how was the pottery class?",
        "Messy but fun, I made a lopsided bowl",
        "Pictures or it didn't happen",
        "Only if you promise not to laugh",
        "No promises at all",
        "Fine, but the bowl has feelings",
        "I will compliment the bowl first",
        "It likes compliments about its shape",
        "Such a bold and confident lean",
        "Okay you passed the test",
        "What do I win?",
        "Soup, served in a leaning bowl",
    ).mapIndexed { i, text -> ReadMessage(if (i % 2 == 0) me else them, text) }

    private fun msg(text: String, sender: StitchSender = them, time: String? = null) = ReadMessage(sender, text, time)
    private fun top(text: String, sender: StitchSender = them) = ReadMessage(sender, text, cutTop = true)
    private fun bottom(text: String, sender: StitchSender = them) = ReadMessage(sender, text, cutBottom = true)
    private fun batch(vararg messages: ReadMessage) = ReadBatch(messages.toList())
    private fun words(vararg texts: String) = ReadBatch(texts.map { msg(it) })
    private fun part(from: Int, until: Int) = ReadBatch(chat.subList(from, until))
    private fun stitch(vararg batches: ReadBatch, direction: ScrollDirection? = null) =
        ConversationStitcher.stitch(batches.toList(), direction)

    private fun StitchResult.texts() = messages.map { it.text }
    private fun assertWholeChat(result: StitchResult) {
        assertEquals(chat.map { it.text }, result.texts())
        assertEquals(chat.map { it.sender }, result.messages.map { it.sender })
        assertEquals(emptyList<Int>(), result.gaps)
    }

    // Both directions.

    @Test fun scrollingDownJoinsInOrder() {
        val result = stitch(part(0, 5), part(3, 9), part(7, 12))
        assertWholeChat(result)
        assertEquals(4, result.mergedMessages)
        assertEquals(ScrollDirection.DOWN, result.direction)
        assertEquals(DirectionSource.OVERLAP, result.directionSource)
    }

    @Test fun scrollingUpJoinsOldestFirst() {
        val result = stitch(part(7, 12), part(3, 9), part(0, 5))
        assertWholeChat(result)
        assertEquals(ScrollDirection.UP, result.direction)
        assertEquals(DirectionSource.OVERLAP, result.directionSource)
    }

    @Test fun scrollingBackALittleRepeatsNothing() =
        assertWholeChat(stitch(part(0, 5), part(3, 8), part(1, 6), part(3, 8), part(6, 12)))

    @Test fun scrollingBackPastTheStartAddsWhatsAbove() =
        assertWholeChat(stitch(part(4, 8), part(6, 12), part(4, 8), part(0, 6)))

    @Test fun theSameScreenTwiceIsKeptOnce() {
        val result = stitch(part(0, 12), part(0, 12))
        assertWholeChat(result)
        assertEquals(12, result.mergedMessages)
        assertEquals(DirectionSource.ASSUMED, result.directionSource)
    }

    @Test fun aSmallerBatchInsideAnotherAddsNothing() = assertWholeChat(stitch(part(0, 12), part(4, 7)))

    @Test fun aLargerBatchAroundAnotherFillsBothSides() = assertWholeChat(stitch(part(4, 7), part(0, 12)))

    @Test fun mostBatchesDecideTheDirection() {
        val result = stitch(part(8, 12), part(6, 10), part(7, 11), part(4, 9), part(0, 6))
        assertWholeChat(result)
        assertEquals(ScrollDirection.UP, result.direction)
    }

    @Test fun oneBatchIsUnchangedAndAssumedDown() {
        val result = stitch(part(0, 12))
        assertWholeChat(result)
        assertEquals(ScrollDirection.DOWN, result.direction)
        assertEquals(DirectionSource.ASSUMED, result.directionSource)
        assertEquals(0, result.mergedMessages)
    }

    // The override.

    @Test fun theOverrideOrdersBatchesThatDontOverlap() {
        val result = stitch(part(6, 9), part(0, 3), direction = ScrollDirection.UP)
        assertEquals((chat.subList(0, 3) + chat.subList(6, 9)).map { it.text }, result.texts())
        assertEquals(listOf(3), result.gaps)
        assertEquals(DirectionSource.OVERRIDE, result.directionSource)
    }

    @Test fun overlapsStillPlaceMessagesWhenTheOverrideIsWrong() {
        val result = stitch(part(0, 6), part(4, 12), direction = ScrollDirection.UP)
        assertWholeChat(result)
        assertEquals(ScrollDirection.UP, result.direction)
    }

    @Test fun theDetectedDirectionOrdersAGapToo() {
        val result = stitch(part(9, 12), part(7, 11), part(0, 3))
        assertEquals((chat.subList(0, 3) + chat.subList(7, 12)).map { it.text }, result.texts())
        assertEquals(listOf(3), result.gaps)
    }

    @Test fun theOverrideSettlesATie() {
        // "tick tock" fits equally well either way.
        val a = words("tick tick", "tock tock", "tick tick x", "tick tick", "tock tock")
        val b = words("tick tick", "tock tock", "other words", "tick tick", "tock tock")
        assertEquals("tick tick x", stitch(a, b, direction = ScrollDirection.DOWN).texts()[2])
        assertEquals("other words", stitch(a, b, direction = ScrollDirection.UP).texts()[2])
    }

    // Reading errors.

    private fun joinsWith(second: String, first: String = "Fine, but the bowl has feelings") {
        val result = stitch(words("No promises at all", first), words("No promises at all", second, "Soup tonight then"))
        assertEquals(listOf("No promises at all", first, "Soup tonight then"), result.texts())
        assertEquals(emptyList<Int>(), result.gaps)
    }

    @Test fun caseIsIgnored() = joinsWith("FINE, but the Bowl has feelings")
    @Test fun spacingIsIgnored() = joinsWith("Fine,  but the bowl\nhas feel ings")
    @Test fun punctuationIsIgnored() = joinsWith("Fine but the bowl has feelings...")
    @Test fun curlyQuotesAreIgnored() = joinsWith("it\u2019s \u201cfine\u201d really", first = "it's \"fine\" really")
    @Test fun oneWrongLetterIsTolerated() = joinsWith("Fine, but the bowi has feelings")
    @Test fun twoWrongLettersAreTolerated() = joinsWith("Fine, but tne bowl has feelinqs")
    @Test fun aMissingLetterIsTolerated() = joinsWith("Fine, but the bowl has feeings")
    @Test fun emojiVariantsAreTheSame() = joinsWith("love it \u2764 \uD83D\uDC4D", first = "love it \u2764\uFE0F \uD83D\uDC4D\uD83C\uDFFD")

    private fun keepsApart(first: String, second: String) {
        val result = stitch(words("No promises at all", first), words("No promises at all", second))
        assertEquals(listOf("No promises at all", first, "No promises at all", second), result.texts())
        assertEquals(listOf(2), result.gaps)
    }

    @Test fun threeWrongLettersAreTooMany() = keepsApart("Fine, but the bowl has feelings", "Fine, bat tne bowl has feelinqs")
    @Test fun differentNumbersAreDifferentMessages() = keepsApart("See you there at 7 then", "See you there at 8 then")
    @Test fun shortWordsMustMatchExactly() = keepsApart("no", "ok")
    @Test fun differentPunctuationAloneIsDifferent() = keepsApart("?", "!!")
    @Test fun differentTimesAreDifferentMessages() {
        val result = stitch(
            batch(msg("Good morning sunshine", time = "8:01 AM"), msg("Sleep well?", time = "8:02 AM")),
            batch(msg("Good morning sunshine", time = "8:05 AM"), msg("Sleep well?", time = "8:06 AM")),
        )
        assertEquals(4, result.messages.size)
        assertEquals(listOf(2), result.gaps)
    }

    // Cut-off messages.

    private val long = "Honestly the best part was when the teacher said my bowl had character"

    @Test fun aMessageCutAtTheBottomIsCompleted() {
        val result = stitch(
            batch(msg("Tell me everything", me), bottom("Honestly the best part was")),
            batch(msg("Tell me everything", me), msg(long), msg("High praise", me)),
        )
        assertEquals(listOf("Tell me everything", long, "High praise"), result.texts())
        assertFalse(result.messages[1].cutBottom)
    }

    @Test fun aMessageCutAtTheTopIsCompleted() {
        val result = stitch(
            batch(msg("Tell me everything", me), msg(long), msg("High praise", me)),
            batch(top("said my bowl had character"), msg("High praise", me), msg("The highest")),
        )
        assertEquals(listOf("Tell me everything", long, "High praise", "The highest"), result.texts())
        assertFalse(result.messages[1].cutTop)
    }

    @Test fun aCutMessageIsCompletedWhenScrollingUp() {
        val result = stitch(
            batch(top("said my bowl had character"), msg("High praise", me), msg("The highest")),
            batch(msg("Tell me everything", me), msg(long), msg("High praise", me)),
        )
        assertEquals(listOf("Tell me everything", long, "High praise", "The highest"), result.texts())
    }

    @Test fun aLongCutPieceProvesTheOverlapAlone() {
        val result = stitch(batch(msg("Go on", me), bottom("Honestly the best part was when")), batch(msg(long), msg("Ha", me)))
        assertEquals(listOf("Go on", long, "Ha"), result.texts())
        assertEquals(emptyList<Int>(), result.gaps)
    }

    @Test fun aShortCutPieceAloneProvesNothing() {
        val result = stitch(batch(msg("Go on", me), bottom("Honestly")), batch(msg(long), msg("Ha", me)))
        assertEquals(listOf("Go on", "Honestly", long, "Ha"), result.texts())
        assertEquals(listOf(2), result.gaps)
        assertTrue(result.messages[1].cutBottom)
    }

    @Test fun halvesOfATallMessageAreJoinedWhereTheyRepeat() {
        val result = stitch(batch(msg("Go on", me), bottom(long.take(50))), batch(top(long.drop(20)), msg("Ha", me)))
        assertEquals(listOf("Go on", long, "Ha"), result.texts())
        assertFalse(result.messages[1].cutTop || result.messages[1].cutBottom)
    }

    @Test fun halvesThatDontRepeatStayApart() {
        val result = stitch(batch(msg("Go on", me), bottom(long.take(30))), batch(top(long.drop(35)), msg("Ha", me)))
        assertEquals(4, result.messages.size)
        assertEquals(listOf(2), result.gaps)
    }

    @Test fun aMiddlePieceFitsInsideTheWholeMessage() {
        val piece = ReadMessage(them, "part was when the teacher said", cutTop = true, cutBottom = true)
        assertEquals(listOf("Go on", long), stitch(batch(msg("Go on", me), msg(long)), batch(piece)).texts())
    }

    @Test fun theLongerOfTwoCutReadingsIsKept() {
        val result = stitch(
            batch(msg("Tell me everything", me), bottom("Honestly the best")),
            batch(msg("Tell me everything", me), bottom("Honestly the best part was when")),
        )
        assertEquals("Honestly the best part was when", result.messages[1].text)
        assertTrue(result.messages[1].cutBottom)
    }

    @Test fun aCutPieceFromAnotherMessageDoesntMatch() {
        val result = stitch(
            batch(msg("Tell me everything", me), bottom("The teacher laughed")),
            batch(msg("Tell me everything", me), msg(long)),
        )
        assertEquals(listOf(2), result.gaps)
    }

    // Real repeats.

    @Test fun repeatsInsideABatchSurvive() {
        val result = stitch(words("That was wild", "haha", "haha", "ok", "ok"))
        assertEquals(listOf("That was wild", "haha", "haha", "ok", "ok"), result.texts())
    }

    @Test fun repeatsInsideAnOverlapSurvive() {
        val result = stitch(words("That was wild", "haha", "haha", "Right?"), words("haha", "haha", "Right?", "So wild"))
        assertEquals(listOf("That was wild", "haha", "haha", "Right?", "So wild"), result.texts())
        assertEquals(emptyList<Int>(), result.gaps)
    }

    @Test fun aShortRepeatAcrossBatchesIsKeptWithAGap() {
        val result = stitch(words("That was wild", "haha"), words("haha", "So wild"))
        assertEquals(listOf("That was wild", "haha", "haha", "So wild"), result.texts())
        assertEquals(listOf(2), result.gaps)
    }

    @Test fun onlyRepeatsInCommonIsNotAnOverlap() {
        val result = stitch(words("That was wild", "ok", "ok"), words("ok", "ok", "So wild"))
        assertEquals(6, result.messages.size)
        assertEquals(listOf(3), result.gaps)
    }

    @Test fun aRepeatNextToTheOverlapSurvives() {
        // He really sent "ok" twice: only the first was on the first screen.
        val result = stitch(words("See you at the market", "ok"), words("See you at the market", "ok", "ok", "Bye now"))
        assertEquals(listOf("See you at the market", "ok", "ok", "Bye now"), result.texts())
    }

    @Test fun aLongMessageSentTwiceIsNotEnoughAlone() {
        val same = "Good morning, hope your day is lovely"
        val result = stitch(words(same, "Thank you", same), words(same, "Off to work"))
        assertEquals(5, result.messages.size)
        assertEquals(listOf(3), result.gaps)
    }

    @Test fun aLongMessageAloneProvesTheOverlap() {
        val result = stitch(words("Well?", long), words(long, "Wow"))
        assertEquals(listOf("Well?", long, "Wow"), result.texts())
        assertEquals(1, result.mergedMessages)
    }

    @Test fun aMediumMessageAloneNeedsTheSameTime() {
        assertEquals(1, stitch(words("Well?", "Soup is ready now"), words("Soup is ready now", "Wow")).gaps.size)
        val timed = stitch(
            batch(msg("Well?"), msg("Soup is ready now", time = "7:10 PM")),
            batch(msg("Soup is ready now", time = "7:10 pm"), msg("Wow")),
        )
        assertEquals(listOf("Well?", "Soup is ready now", "Wow"), timed.texts())
    }

    @Test fun aMisreadLongMessageAloneProvesNothing() {
        assertEquals(1, stitch(words("Well?", long), words(long.replace("teacher", "teecher"), "Wow")).gaps.size)
    }

    // Senders.

    @Test fun anUnknownSenderIsFilledInEitherWay() {
        val known = batch(msg("Tell me everything", me), msg(long, them))
        val blank = batch(msg("Tell me everything", unknown), msg(long, unknown))
        for (result in listOf(stitch(known, blank), stitch(blank, known))) {
            assertEquals(listOf(me, them), result.messages.map { it.sender })
            assertEquals(emptyList<Int>(), result.conflicts)
        }
    }

    @Test fun disagreeingSendersBecomeUnknownAndFlagged() {
        val result = stitch(
            batch(msg("Tell me everything", me), msg("yes", me), msg("High praise", me)),
            batch(msg("Tell me everything", me), msg("yes", them), msg("High praise", me)),
        )
        assertEquals(listOf(me, unknown, me), result.messages.map { it.sender })
        assertEquals(listOf(1), result.conflicts)
        assertTrue(result.messages[1].senderConflict)
    }

    @Test fun aConflictStaysFlaggedAfterMoreReadings() {
        fun reading(sender: StitchSender) = batch(msg("Tell me everything", me), msg("yes", sender), msg("High praise", me))
        val result = stitch(reading(me), reading(them), reading(them), reading(unknown))
        assertEquals(unknown, result.messages[1].sender)
        assertEquals(listOf(1), result.conflicts)
        assertEquals(4, result.messages[1].readings)
    }

    @Test fun aSharedMessageAloneWithDisagreeingSendersIsKeptTwice() {
        val result = stitch(batch(msg("Well?"), msg(long, me)), batch(msg(long, them), msg("Wow")))
        assertEquals(4, result.messages.size)
        assertEquals(emptyList<Int>(), result.conflicts)
    }

    @Test fun shortMessagesFromDifferentPeopleProveNothing() {
        val result = stitch(batch(msg("haha", me), msg("yes ok", me)), batch(msg("haha", them), msg("yes ok", them)))
        assertEquals(4, result.messages.size)
    }

    // Gaps.

    @Test fun batchesWithNothingInCommonKeepBothWithAGap() {
        val result = stitch(part(0, 4), part(6, 12))
        assertEquals((chat.subList(0, 4) + chat.subList(6, 12)).map { it.text }, result.texts())
        assertEquals(listOf(4), result.gaps)
        assertEquals(0, result.mergedMessages)
    }

    @Test fun severalGapsAreAllMarked() =
        assertEquals(listOf(2, 4), stitch(part(0, 2), part(4, 6), part(8, 10)).gaps)

    @Test fun joiningCarriesOnAfterAGap() {
        val result = stitch(part(0, 3), part(5, 9), part(7, 12))
        assertEquals(listOf(3), result.gaps)
        assertEquals(10, result.messages.size)
    }

    // Empty input.

    @Test fun noBatchesGiveAnEmptyConversation() {
        val result = stitch()
        assertEquals(0, result.messages.size)
        assertEquals(emptyList<Int>(), result.gaps)
    }

    @Test fun emptyBatchesAreSkippedWithoutAGap() =
        assertWholeChat(stitch(ReadBatch(emptyList()), part(0, 7), ReadBatch(emptyList()), part(5, 12), ReadBatch(emptyList())))

    @Test fun blankMessagesAreDropped() = assertEquals(listOf("Hello"), stitch(words(" ", "Hello", "\n")).texts())

    // Times, privacy and determinism.

    @Test fun aTimeIsKeptFromWhicheverReadingHasIt() {
        val result = stitch(
            batch(msg("Tell me everything"), msg("High praise")),
            batch(msg("Tell me everything", time = "9:41 PM"), msg("High praise")),
        )
        assertEquals("9:41 PM", result.messages[0].timeLabel)
        assertNull(result.messages[1].timeLabel)
    }

    @Test fun nothingPrintsTextOrTimes() {
        val input = batch(msg("Secret words", time = "9:41 PM"))
        val result = stitch(input)
        val printed = listOf(input, input.messages[0], result, result.messages[0], result.messages).joinToString()
        assertFalse("Secret" in printed)
        assertFalse("9:41" in printed)
    }

    @Test fun theSameInputGivesTheSameResult() {
        fun run() = stitch(part(0, 5), part(3, 9), part(1, 4), part(9, 12))
        assertEquals(run().messages.map { it.toString() to it.text }, run().messages.map { it.toString() to it.text })
        assertEquals(run().gaps, run().gaps)
    }

    /** 2,000 invented messages, many of them short repeats. */
    private fun longChat(): List<ReadMessage> {
        val random = Random(117)
        val vocabulary = listOf("soup", "bowl", "market", "sunny", "kite", "lantern", "maple", "ferry", "puzzle", "violin")
        return List(2_000) { i ->
            val text = if (random.nextInt(4) == 0) listOf("ok", "haha", "yes").random(random)
            else List(6) { vocabulary.random(random) }.joinToString(" ") + " $i"
            ReadMessage(if (random.nextBoolean()) me else them, text)
        }
    }

    @Test fun aLongRecordingComesBackExactly() {
        val all = longChat()
        val down = (0 until 2_000 step 7).map { ReadBatch(all.subList(it, minOf(it + 12, 2_000))) }
        for (batches in listOf(down, down.reversed())) {
            val result = ConversationStitcher.stitch(batches)
            assertEquals(emptyList<Int>(), result.gaps)
            assertEquals(all.map { it.text }, result.texts())
        }
    }

    @Test fun twoThousandMessagesTakeUnderASecond() {
        val all = longChat()
        val small = (0 until 2_000 step 7).map { ReadBatch(all.subList(it, minOf(it + 12, 2_000))) }
        val large = listOf(ReadBatch(all.subList(0, 1_100)), ReadBatch(all.subList(900, 2_000)))
        val repeats = List(2) { ReadBatch(List(1_000) { msg("ok") }) }
        for (batches in listOf(small, large, repeats)) {
            ConversationStitcher.stitch(batches)
            val millis = measureTimeMillis { ConversationStitcher.stitch(batches) }
            assertTrue("Took $millis ms", millis < 1_000)
        }
    }

    @Test fun repeatedShortMessagesJoinIdenticallyUpwardAndDownward() {
        val conversation = listOf(
            msg("Which movie tonight?", me),
            msg("ok", them),
            msg("haha", them),
            msg("yes", me),
            msg("Wait, the sci-fi one?", me),
            msg("ok", them),
            msg("yep", them),
            msg("sounds good", me),
            msg("haha", them),
            msg("ok", me),
            msg("Leave around seven?", me),
            msg("yes", them),
            msg("sounds good", them),
            msg("ok", me),
        )
        val downward = listOf(
            ReadBatch(conversation.subList(0, 6)),
            ReadBatch(conversation.subList(3, 10)),
            ReadBatch(conversation.subList(7, 14)),
        )
        val upward = downward.reversed()

        val downResult = ConversationStitcher.stitch(downward)
        val upResult = ConversationStitcher.stitch(upward)

        assertEquals(ScrollDirection.DOWN, downResult.direction)
        assertEquals(ScrollDirection.UP, upResult.direction)
        assertEquals(emptyList<Int>(), downResult.gaps)
        assertEquals(emptyList<Int>(), upResult.gaps)
        assertEquals(conversation.map { it.text }, downResult.texts())
        assertEquals(conversation.map { it.text }, upResult.texts())
        assertEquals(conversation.map { it.sender }, downResult.messages.map { it.sender })
        assertEquals(conversation.map { it.sender }, upResult.messages.map { it.sender })
    }

    @Test fun repeatedShortMessagesOnlyOverlapKeepGapInBothDirections() {
        val earlier = words("Ready for coffee?", "ok", "haha", "ok")
        val later = words("ok", "haha", "ok", "See you at noon")

        val down = ConversationStitcher.stitch(listOf(earlier, later))
        val up = ConversationStitcher.stitch(listOf(later, earlier), direction = ScrollDirection.UP)

        assertEquals(listOf(4), down.gaps)
        assertEquals(listOf(4), up.gaps)
        assertEquals(listOf("Ready for coffee?", "ok", "haha", "ok", "ok", "haha", "ok", "See you at noon"), down.texts())
        assertEquals(listOf("Ready for coffee?", "ok", "haha", "ok", "ok", "haha", "ok", "See you at noon"), up.texts())
    }

    @Test fun repeatedShortMessageAdjacentToOverlapSurvivesUpwardAndDownward() {
        val earlier = words("Meet by the fountain?", "ok", "haha")
        val later = words("Meet by the fountain?", "ok", "haha", "haha", "ok", "Bringing snacks")

        val down = ConversationStitcher.stitch(listOf(earlier, later))
        val up = ConversationStitcher.stitch(listOf(later, earlier))

        assertEquals(emptyList<Int>(), down.gaps)
        assertEquals(emptyList<Int>(), up.gaps)
        assertEquals(listOf("Meet by the fountain?", "ok", "haha", "haha", "ok", "Bringing snacks"), down.texts())
        assertEquals(listOf("Meet by the fountain?", "ok", "haha", "haha", "ok", "Bringing snacks"), up.texts())
    }
}
