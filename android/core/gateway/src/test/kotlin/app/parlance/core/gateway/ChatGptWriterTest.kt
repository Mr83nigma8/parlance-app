package app.parlance.core.gateway

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replies through his ChatGPT plan, against an invented OpenAI on this computer. Everyone here is invented. */
class ChatGptWriterTest {
    private val openAi = FakeOpenAi()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = ChatGptHttp { chatGptClientBuilder().build() }
    private val api = ChatGptApi(openAi.config, http)
    private val account = ChatGptAccount(MemoryChatGptStore(), scope, api, ChatGptSignIn(openAi.config, http))
    private val writer = ChatGptWriter(account, api) { "testnonce" }

    /** TEST FAKE of Gemini: counts what it's asked and gives [geminiSays]. */
    private var geminiAsked = 0
    private var geminiSays: ReplyOutcome = ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST from Gemini", "why")))
    private val gemini = object : ReplyRepository {
        override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome {
            geminiAsked++
            return geminiSays
        }
    }
    private val choice = object : WriterChoice {
        override var writer = Writer.CHATGPT
            private set

        override fun choose(writer: Writer) {
            this.writer = writer
        }
    }
    private val chosen = ChosenWriter(gemini, writer, choice)

    @After
    fun stop() {
        scope.cancel()
        openAi.close()
    }

    private fun signIn() = runBlocking {
        val done = CompletableDeferred<ChatGptProblem?>()
        account.signIn(openAi.allows, {}) { done.complete(it) }
        assertNull(done.await())
        openAi.tokensUsed.clear()
    }

    private fun them(text: String) = ConversationMessage(Speaker.THEM, text)

    private fun request(vararg messages: String = arrayOf("TEST Hey, it's Robin! Salsa on Friday?"), goal: ReplyGoal = ReplyGoal.KEEP_IT_GOING, draft: String? = null) =
        ReplyRequestBuilder.build(messages.map(::them), goal, ReplyTone.PLAYFUL, names = listOf("Robin"), draft = draft)!!

    private fun ask(request: PreparedReplyRequest = request()): ReplyOutcome = runBlocking { chosen.suggestReplies(request) }

    private fun body(index: Int = 0): JsonObject = Json.parseToJsonElement(openAi.asked[index]).jsonObject

    private fun JsonObject.string(name: String) = getValue(name).jsonPrimitive.content

    private val two = """{"suggestions":[{"text":"TEST Friday works, [[PERSON_1]]","why":"Says yes."},{"text":"TEST Only if you lead","why":"Playful."}]}"""

    @Test
    fun ideasComeFromHisOwnPlanWithTheSameRulesAndHiddenNames() {
        signIn()
        openAi.answers += 200 to openAi.streamed(two)
        val outcome = ask() as ReplyOutcome.Suggestions

        assertEquals(listOf("TEST Friday works, Robin", "TEST Only if you lead"), outcome.suggestions.map { it.text })
        assertEquals(Writer.CHATGPT, outcome.writer)
        assertNull(outcome.insteadOf)
        assertEquals("Gemini isn't asked, so it doesn't count toward its limit", 0, geminiAsked)

        val body = body()
        assertEquals("gpt-9.2-sol", body.string("model"))
        assertEquals("false", body.string("store"))
        assertEquals("true", body.string("stream"))
        // Only what this way in supports: anything else is refused.
        assertEquals(setOf("model", "instructions", "input", "store", "stream", "reasoning", "text"), body.keys)
        assertEquals("low", body.getValue("reasoning").jsonObject.string("effort"))
        val format = body.getValue("text").jsonObject.getValue("format").jsonObject
        assertEquals("json_schema", format.string("type"))
        assertEquals("true", format.string("strict"))
        assertFalse("No name leaves the phone", "Robin" in openAi.asked.single())
        assertTrue("Goal: " in body.string("instructions"))
        val said = body.getValue("input").jsonArray.single().jsonObject
        assertEquals("user", said.string("role"))
        assertTrue("Salsa on Friday?" in said.string("content"))
        assertEquals(listOf("Bearer test-access-1"), openAi.tokensUsed.toList())
    }

    @Test
    fun aRewriteGetsMoreThoughtAndSaysWhatKindEachIs() {
        signIn()
        openAi.answers += 200 to openAi.streamed("""{"suggestions":[{"kind":"fresh","text":"TEST So who leads?","why":"New angle."}]}""")
        val outcome = ask(request(draft = "TEST i like to dance to")) as ReplyOutcome.Suggestions
        assertEquals(RewriteKind.FRESH, outcome.suggestions.single().kind)
        assertEquals("medium", body().getValue("reasoning").jsonObject.string("effort"))
    }

    @Test
    fun anOldTokenIsRenewedOnceAndAMissingModelReplacedOnce() {
        signIn()
        openAi.answers += 401 to """{"error":{"code":"invalid_token","message":"TEST"}}"""
        openAi.answers += 404 to """{"error":{"code":"model_not_found","message":"TEST"}}"""
        openAi.answers += 200 to openAi.streamed(two)
        openAi.models = """{"models":[{"slug":"gpt-9.3-sol","display_name":"TEST","visibility":"list"}]}"""
        assertEquals(Writer.CHATGPT, (ask() as ReplyOutcome.Suggestions).writer)
        assertEquals(listOf("gpt-9.2-sol", "gpt-9.2-sol", "gpt-9.3-sol"), openAi.asked.indices.map { body(it).string("model") })
        assertEquals("Bearer test-access-2", openAi.tokensUsed.last())

        // Turned down again right after a new one: that isn't about the token.
        repeat(2) { openAi.answers += 401 to "{}" }
        assertEquals(ChatGptProblem.SIGN_IN_AGAIN, (ask() as ReplyOutcome.Suggestions).insteadOf)
    }

    @Test
    fun aModelWithoutFixedShapesIsToldTheShapeInWords() {
        signIn()
        openAi.answers += 400 to """{"error":{"code":"subscription_sharing_unsupported_capability"}}"""
        openAi.answers += 200 to openAi.streamed("```json\n$two\n```")
        assertEquals(2, (ask() as ReplyOutcome.Suggestions).suggestions.size)
        assertEquals(setOf("model", "instructions", "input", "store", "stream"), body(1).keys)
        assertTrue("\"suggestions\":[" in body(1).string("instructions"))
    }

    @Test
    fun whenThePlanIsUsedUpGeminiWritesAndSaysSo() {
        signIn()
        openAi.answers += 429 to """{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}"""
        val outcome = ask() as ReplyOutcome.Suggestions
        assertEquals("TEST from Gemini", outcome.suggestions.single().text)
        assertEquals(Writer.GEMINI, outcome.writer)
        assertEquals(ChatGptProblem.LIMIT_REACHED, outcome.insteadOf)

        geminiSays = ReplyOutcome.NoKey
        openAi.answers += 429 to """{"error":{"code":"subscription_sharing_v2_usage_limit_exceeded"}}"""
        assertEquals(ReplyOutcome.BothFailed(ChatGptProblem.LIMIT_REACHED, ReplyOutcome.NoKey), ask())
    }

    @Test
    fun onlyAFinishedAnswerCounts() {
        signIn()
        val half = openAi.streamed(two).substringBefore("event: response.completed")
        val failed = half + "data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"server_error\"}}}\n\n"
        for (answer in listOf(half, failed, openAi.streamed("TEST not JSON"), openAi.streamed("""{"suggestions":[{"text":"","why":""}]}"""))) {
            openAi.answers += 200 to answer
            assertEquals(ChatGptProblem.UNAVAILABLE, (ask() as ReplyOutcome.Suggestions).insteadOf)
        }
    }

    @Test
    fun whatChatGptWontWriteIsntPassedOnToGemini() {
        signIn()
        val refusal = "data: {\"type\":\"response.refusal.delta\",\"delta\":\"TEST no\"}\n\n"
        val filtered = "data: {\"type\":\"response.incomplete\",\"response\":{\"incomplete_details\":{\"reason\":\"content_filter\"}}}\n\n"
        for (answer in listOf(200 to refusal, 200 to filtered, 200 to openAi.streamed("""{"suggestions":[]}"""), 400 to """{"error":{"code":"invalid_prompt"}}""")) {
            openAi.answers += answer
            val outcome = ask()
            assertEquals(ReplyOutcome.Blocked, outcome)
            assertTrue(outcome.isBlocked)
        }
        assertEquals(0, geminiAsked)
    }

    @Test
    fun someoneUnder18IsNeverSentAnywhereUnlessItsToEndIt() {
        signIn()
        assertEquals(ReplyOutcome.Under18, ask(request("I'm 16 btw")))
        assertTrue(openAi.asked.isEmpty())
        openAi.answers += 200 to openAi.streamed(two)
        assertTrue(ask(request("I'm 16 btw", goal = ReplyGoal.END_KINDLY)) is ReplyOutcome.Suggestions)
    }

    @Test
    fun geminiWritesWhenItsChosenOrChatGptIsntConnected() {
        assertEquals("Never signed in", ChatGptProblem.SIGN_IN_AGAIN, (ask() as ReplyOutcome.Suggestions).insteadOf)
        choice.choose(Writer.GEMINI)
        assertNull((ask() as ReplyOutcome.Suggestions).insteadOf)
        assertTrue(openAi.asked.isEmpty())
    }

    @Test
    fun theSwitchIsThereOnceHesConnected() = runBlocking {
        val writers = ConnectedWriters(account, choice)
        assertFalse(writers.hasChoice())
        signIn()
        assertTrue(writers.hasChoice())
        writers.choose(Writer.GEMINI)
        assertEquals(Writer.GEMINI, writers.chosen)
        account.disconnect()
        assertFalse(writers.hasChoice())
    }

    @Test
    fun noInternetIsJustThat() {
        signIn()
        openAi.close()
        assertEquals(ReplyOutcome.NoConnection, ask())
        assertEquals(0, geminiAsked)
    }

    @Test
    fun everyDocumentedProblemIsUnderstood() {
        val meanings = mapOf(
            ("subscription_sharing_user_not_eligible" to 403) to ChatGptProblem.NO_PLAN_USE,
            ("subscription_sharing_usage_limit_exceeded" to 429) to ChatGptProblem.LIMIT_REACHED,
            ("subscription_sharing_usage_unavailable" to 503) to ChatGptProblem.UNAVAILABLE,
            ("subscription_sharing_user_unavailable" to 503) to ChatGptProblem.UNAVAILABLE,
            ("subscription_sharing_route_not_supported" to 403) to ChatGptProblem.NEEDS_UPDATE,
            ("subscription_sharing_invalid_user" to 401) to ChatGptProblem.SIGN_IN_AGAIN,
            ("chatpass_v2_scope_not_authorized" to 403) to ChatGptProblem.NO_PLAN_USE,
            (null to 500) to ChatGptProblem.UNAVAILABLE,
        )
        for ((error, meaning) in meanings) assertEquals("$error", meaning, problemFor(error.second, error.first))
    }
}
