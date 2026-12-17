package app.parlance.core.gateway

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/** Runs the real HTTP client against a local stand-in for the gateway. No live service is called. */
class HttpReplyRepositoryTest {

    private val server = MockWebServer()

    private val request = ReplyRequestBuilder.build(
        listOf(ConversationMessage(Speaker.THEM, "Free on Friday?")),
        ReplyGoal.MAKE_PLANS,
        ReplyTone.WARM,
    )!!

    private class FixedTokens(
        private val id: TokenResult,
        private val appCheck: TokenResult,
    ) : IdTokenProvider, AppCheckTokenProvider {
        override suspend fun idToken(): TokenResult = id

        override suspend fun appCheckToken(): TokenResult = appCheck
    }

    @Before
    fun startServer() {
        server.start()
    }

    @After
    fun stopServer() {
        server.close()
    }

    private fun repository(
        baseUrl: String = server.url("/").toString(),
        idToken: TokenResult = TokenResult.Token("id-token"),
        appCheckToken: TokenResult = TokenResult.Token("app-check-token"),
    ): ReplyRepository {
        val tokens = FixedTokens(idToken, appCheckToken)
        return HttpReplyRepository(GatewayConfig(baseUrl), tokens, tokens) { OkHttpClient() }
    }

    private fun respond(code: Int, body: String = "", retryAfter: String? = null) {
        val response = MockResponse.Builder().code(code).body(body)
        if (retryAfter != null) response.addHeader("Retry-After", retryAfter)
        server.enqueue(response.build())
    }

    private fun ask(repository: ReplyRepository = repository()): ReplyOutcome =
        runBlocking { repository.suggestReplies(request) }

    @Test
    fun sendsTheSignedInRequestTheGatewayExpects() {
        respond(200, """{"suggestions":[{"text":"Friday works!","why":"Short and specific."}],"model":"test"}""")

        val outcome = ask()

        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/v1/replies", sent.target)
        assertEquals("Bearer id-token", sent.headers["Authorization"])
        assertEquals("app-check-token", sent.headers["X-Firebase-AppCheck"])
        assertEquals("application/json; charset=utf-8", sent.headers["Content-Type"])
        assertEquals(request.body, sent.body?.utf8())
        assertEquals(
            ReplyOutcome.Suggestions(listOf(ReplySuggestion("Friday works!", "Short and specific."))),
            outcome,
        )
    }

    @Test
    fun aBaseAddressWithAPathKeepsIt() {
        respond(200, """{"suggestions":[{"text":"Hi"}],"model":"test"}""")

        ask(repository(baseUrl = server.url("/gateway/").toString()))

        assertEquals("/gateway/v1/replies", server.takeRequest().target)
    }

    @Test
    fun usesAtMostFiveSuggestionsAndSkipsBlankOnes() {
        respond(
            200,
            """{"suggestions":[{"text":"  "},{"text":"One","extra":1},{"text":"Two"},{"text":"Three"},""" +
                """{"text":"Four"},{"text":"Five"},{"text":"Six"}],"model":"test","added":true}""",
        )

        val outcome = ask() as ReplyOutcome.Suggestions

        assertEquals(listOf("One", "Two", "Three", "Four", "Five"), outcome.suggestions.map { it.text })
        assertEquals(null, outcome.suggestions.first().why)
    }

    @Test
    fun anAnswerWithNothingUsableMeansUnavailable() {
        respond(200, "not json")
        assertEquals(ReplyOutcome.Unavailable, ask())

        respond(200, """{"suggestions":[{"text":" "}],"model":"test"}""")
        assertEquals(ReplyOutcome.Unavailable, ask())
    }

    @Test
    fun aRefusedSignInMeansSignedOut() {
        respond(401, """{"error":{"code":"unauthenticated","message":"Sign-in or app verification failed."}}""")

        assertEquals(ReplyOutcome.SignedOut, ask())
    }

    @Test
    fun theDailyLimitCarriesTheWaitFromRetryAfter() {
        respond(429, """{"error":{"code":"quota_exceeded","message":"Try again later."}}""", retryAfter = "5400")
        assertEquals(ReplyOutcome.LimitReached(5400), ask())

        respond(429)
        assertEquals(ReplyOutcome.LimitReached(null), ask())

        respond(429, retryAfter = "soon")
        assertEquals(ReplyOutcome.LimitReached(null), ask())
    }

    @Test
    fun refusedRequestsMeanRejected() {
        respond(400, """{"error":{"code":"invalid_request","message":"The request doesn't match."}}""")
        assertEquals(ReplyOutcome.Rejected, ask())

        respond(413)
        assertEquals(ReplyOutcome.Rejected, ask())
    }

    @Test
    fun gatewayFailuresMeanUnavailable() {
        respond(502, """{"error":{"code":"model_unavailable","message":"Try again in a moment."}}""")
        assertEquals(ReplyOutcome.Unavailable, ask())

        respond(500)
        assertEquals(ReplyOutcome.Unavailable, ask())
    }

    @Test
    fun anUnreachableGatewayMeansNoConnection() {
        val gone = MockWebServer()
        gone.start()
        val address = gone.url("/").toString()
        gone.close()

        assertEquals(ReplyOutcome.NoConnection, ask(repository(baseUrl = address)))
    }

    @Test
    fun withoutAnAddressNothingIsSentAndNoClientIsBuilt() {
        var clientBuilt = false
        val notConnected = HttpReplyRepository(
            GatewayConfig(""),
            FirebaseNotConfigured,
            FirebaseNotConfigured,
        ) {
            clientBuilt = true
            OkHttpClient()
        }

        assertEquals(ReplyOutcome.NotConnected, ask(notConnected))
        assertFalse(clientBuilt)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun withoutFirebaseNothingIsSent() {
        val placeholder = HttpReplyRepository(
            GatewayConfig(server.url("/").toString()),
            FirebaseNotConfigured,
            FirebaseNotConfigured,
        ) { OkHttpClient() }

        assertEquals(ReplyOutcome.NotConnected, ask(placeholder))
        assertEquals(ReplyOutcome.NotConnected, ask(repository(appCheckToken = TokenResult.NotConfigured)))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun signedOutBeforeSendingMeansSignedOut() {
        assertEquals(ReplyOutcome.SignedOut, ask(repository(idToken = TokenResult.SignedOut)))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun tokensNeverAppearInToString() {
        assertEquals("Token(redacted)", TokenResult.Token("secret-token").toString())
    }
}
