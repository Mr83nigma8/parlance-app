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
    fun buildsTheBodyTheGatewayExpects() {
        val request = ReplyRequestBuilder.build(
            listOf(them("Free on Friday?"), me("Maybe! Why?")),
            ReplyGoal.MAKE_PLANS,
            ReplyTone.PLAYFUL,
        )!!

        assertEquals(
            """{"conversation":{"messages":[{"from":"them","text":"Free on Friday?"},""" +
                """{"from":"me","text":"Maybe! Why?"}]},"goal":"make_plans","tone":"playful","count":5}""",
            request.body,
        )
        assertEquals(listOf(them("Free on Friday?"), me("Maybe! Why?")), request.messages)
        assertEquals(5, request.count)
        assertEquals(0, request.leftOutMessages)
    }

    @Test
    fun trimsLikeTheGatewayAndDropsBlankMessages() {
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
        assertTrue(request.messages.all { it.text.length <= GatewayLimits.MAX_MESSAGE_LENGTH })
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

        assertEquals(GatewayLimits.MAX_MESSAGES, request.messages.size)
        assertEquals("message 6", request.messages.first().text)
        assertEquals("message 45", request.messages.last().text)
        assertEquals(5, request.leftOutMessages)
    }

    @Test
    fun aPartlySentMessageCountsAsLeftOut() {
        // 45 parts of 1,000 characters, with no spaces to break at.
        val request = build(listOf(me("x".repeat(45 * GatewayLimits.MAX_MESSAGE_LENGTH))))!!

        assertEquals(GatewayLimits.MAX_MESSAGES, request.messages.size)
        assertTrue(request.messages.all { it.text.length == GatewayLimits.MAX_MESSAGE_LENGTH })
        assertEquals(1, request.leftOutMessages)
    }

    @Test
    fun staysWithinTheGatewaysSizeLimit() {
        // 40 messages of 1,000 characters that take 3 bytes each in UTF-8: about 120 KB in all.
        val request = build((1..40).map { them("字".repeat(GatewayLimits.MAX_MESSAGE_LENGTH)) })!!

        assertTrue(request.body.encodeToByteArray().size <= GatewayLimits.MAX_BODY_BYTES)
        // Each message takes 3,025 bytes as JSON, so 21 of them fit and the 19 oldest are left out.
        assertEquals(21, request.messages.size)
        assertEquals(19, request.leftOutMessages)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesACountTheGatewayWouldReject() {
        ReplyRequestBuilder.build(listOf(me("hi")), ReplyGoal.FLIRT, ReplyTone.CALM, count = 6)
    }

    @Test
    fun keepsTheConversationOutOfToString() {
        val request = build(listOf(me("my secret plan")))!!

        assertFalse("secret" in request.toString())
        assertFalse("secret" in request.messages.single().toString())
        assertFalse("secret" in ReplySuggestion("my secret plan", "a secret reason").toString())
    }
}
