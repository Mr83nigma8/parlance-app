package app.parlance.core.gateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyRequestBuilderTest {

    private fun them(text: String) = ConversationMessage(Speaker.THEM, text)

    private fun me(text: String) = ConversationMessage(Speaker.ME, text)

    private fun build(messages: List<ConversationMessage>) =
        ReplyRequestBuilder.build(messages, ReplyGoal.KEEP_IT_GOING, ReplyTone.WARM)

    @Test
    fun keepsTheMessagesGoalToneAndCount() {
        val request = ReplyRequestBuilder.build(
            listOf(them("Free on Friday?"), me("Maybe! Why?")),
            ReplyGoal.MAKE_PLANS,
            ReplyTone.PLAYFUL,
        )!!

        assertEquals(listOf(them("Free on Friday?"), me("Maybe! Why?")), request.messages)
        assertEquals(ReplyGoal.MAKE_PLANS, request.goal)
        assertEquals(ReplyTone.PLAYFUL, request.tone)
        assertEquals(5, request.count)
        assertEquals(0, request.leftOutMessages)
        assertEquals(emptyList<String>(), request.names)
    }

    @Test
    fun quotesTheConversationAsTheGatewayDid() {
        val request = build(listOf(them("Free on Friday?"), me("Maybe! Why?")))!!

        assertEquals(
            """[{"from":"them","text":"Free on Friday?"},{"from":"me","text":"Maybe! Why?"}]""",
            encodeConversation(request.messages.map { MessageDto(it.speaker.wireName, it.text) }),
        )
    }

    @Test
    fun cleansTheNamesToHide() {
        val names = listOf(" Jordan Lee ", "", "Sam", "Sam", "x".repeat(61)) + (1..12).map { "Name$it" }
        val request = ReplyRequestBuilder.build(listOf(me("hi")), ReplyGoal.FLIRT, ReplyTone.CALM, names = names)!!

        assertEquals(ReplyLimits.MAX_NAMES, request.names.size)
        assertEquals(listOf("Jordan Lee", "Sam", "Name1"), request.names.take(3))
    }

    @Test
    fun trimsLikeTheGatewayDidAndDropsBlankMessages() {
        val request = build(listOf(them("  hi \n"), me("﻿"), them(" \t ")))!!

        assertEquals(listOf(them("hi")), request.messages)
        assertEquals(0, request.leftOutMessages)
    }

    @Test
    fun nothingToSendMeansNoRequest() {
        assertNull(build(emptyList()))
        assertNull(build(listOf(me("   "), them("\n"))))
    }

    @Test
    fun splitsLongMessagesAtSpacesWithoutLosingWords() {
        val words = (1..400).joinToString(" ") { "word$it" }

        val request = build(listOf(them(words)))!!

        assertTrue(request.messages.size > 1)
        assertTrue(request.messages.all { it.speaker == Speaker.THEM })
        assertTrue(request.messages.all { it.text.length <= ReplyLimits.MAX_MESSAGE_LENGTH })
        assertEquals(words, request.messages.joinToString(" ") { it.text })
    }

    @Test
    fun neverSplitsAnEmojiInHalf() {
        // The emoji is a surrogate pair at positions 999 and 1000, across the 1,000-character limit.
        val text = "a".repeat(999) + "😀" + "b"

        val request = build(listOf(me(text)))!!

        assertEquals(listOf("a".repeat(999), "😀b"), request.messages.map { it.text })
    }

    @Test
    fun keepsTheLatest40Messages() {
        val request = build((1..45).map { them("message $it") })!!

        assertEquals(ReplyLimits.MAX_MESSAGES, request.messages.size)
        assertEquals("message 6", request.messages.first().text)
        assertEquals("message 45", request.messages.last().text)
        assertEquals(5, request.leftOutMessages)
    }

    @Test
    fun aPartlySentMessageCountsAsLeftOut() {
        // 45 parts of 1,000 characters, with no spaces to break at.
        val request = build(listOf(me("x".repeat(45 * ReplyLimits.MAX_MESSAGE_LENGTH))))!!

        assertEquals(ReplyLimits.MAX_MESSAGES, request.messages.size)
        assertTrue(request.messages.all { it.text.length == ReplyLimits.MAX_MESSAGE_LENGTH })
        assertEquals(1, request.leftOutMessages)
    }

    @Test
    fun staysWithinTheSizeLimit() {
        // 40 messages of 1,000 characters that take 3 bytes each in UTF-8: about 120 KB in all.
        val request = build((1..40).map { them("字".repeat(ReplyLimits.MAX_MESSAGE_LENGTH)) })!!

        val quoted = encodeConversation(request.messages.map { MessageDto(it.speaker.wireName, it.text) })
        assertTrue(quoted.encodeToByteArray().size <= ReplyLimits.MAX_CONVERSATION_BYTES)
        // Each message takes 3,025 bytes as JSON, so 21 of them fit and the 19 oldest are left out.
        assertEquals(21, request.messages.size)
        assertEquals(19, request.leftOutMessages)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesACountOutsideTheLimit() {
        ReplyRequestBuilder.build(listOf(me("hi")), ReplyGoal.FLIRT, ReplyTone.CALM, count = 6)
    }

    @Test
    fun keepsTheConversationOutOfToString() {
        val request = build(listOf(me("my secret plan")))!!

        assertFalse("secret" in request.toString())
        val named = ReplyRequestBuilder.build(listOf(me("hi")), ReplyGoal.FLIRT, ReplyTone.CALM, names = listOf("Jordan"))!!
        assertFalse("Jordan" in named.toString())
        assertFalse("secret" in request.messages.single().toString())
        assertFalse("secret" in ReplySuggestion("my secret plan", "a secret reason").toString())
    }
}
