package app.parlance.core.gateway

import java.net.URI
import java.security.KeyPairGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sign in with ChatGPT against an invented OpenAI on this computer. Live use is awaiting physical-device verification. */
class ChatGptSignInTest {
    private var now = System.currentTimeMillis()
    private val openAi = FakeOpenAi().also { it.clock = { now } }
    private val store = MemoryChatGptStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val http = ChatGptHttp { chatGptClientBuilder().build() }
    private val account = ChatGptAccount(store, scope, ChatGptApi(openAi.config, http), ChatGptSignIn(openAi.config, http, now = { now }), now = { now })

    @After
    fun stop() {
        scope.cancel()
        openAi.close()
    }

    /** How often Parlance was asked to come to the front. */
    private var front = 0

    private fun signIn(open: (URI) -> Boolean = openAi.allows): ChatGptProblem? = runBlocking {
        val done = CompletableDeferred<ChatGptProblem?>()
        account.signIn(open, answered = { front++ }) { done.complete(it) }
        withTimeout(20_000) { done.await() }
    }

    private fun access(refused: String? = null) = runBlocking { account.access(refused) }

    @Test
    fun oneSignInGivesParlanceItsOwnRegistrationAndTheNewestSol() {
        assertNull(signIn())

        val page = openAi.pages.single()
        assertEquals("dynamic_agent_client", page["client_id"])
        assertEquals("Parlance", page["agent_name_hint"])
        assertEquals("code", page["response_type"])
        assertEquals("S256", page["code_challenge_method"])
        assertEquals(openAi.config.api, page["resource"])
        assertTrue(page.getValue("scope").split(' ').containsAll(listOf("openid", "offline_access", "chatgpt.tokens.use.direct")))
        assertTrue(page.getValue("redirect_uri"), Regex("http://127\\.0\\.0\\.1:\\d+/auth/callback").matches(page.getValue("redirect_uri")))
        assertTrue(Regex("urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(page.getValue("ext_agent_host_id")))
        assertFalse("The verifier stays here", openAi.forms.single().getValue("code_verifier") in page.values)

        val saved = store.saved!!
        assertEquals("oaiapp_test", saved.clientId)
        assertEquals(page["ext_agent_host_id"], saved.hostId)
        assertEquals("gpt-9.2-sol", saved.model)
        val ready = account.state.value as ChatGptState.Ready
        assertEquals("test@example.com", ready.email)
        assertEquals("Hidden models aren't offered", listOf("gpt-9.1-sol", "gpt-9.2-sol", "gpt-9.2-astra"), ready.models.map { it.slug })
        for (shown in listOf(saved, ready, account, access())) {
            assertFalse(shown.toString(), Regex("test-access|test-refresh|example\\.com|oaiapp").containsMatchIn(shown.toString()))
        }
    }

    @Test
    fun onlyThisAttemptsAnswerCounts() {
        val problem = signIn { page ->
            val said = FakeOpenAi.fields(page.rawQuery)
            openAi.pages += said
            val back = said.getValue("redirect_uri")
            assertEquals(400, openAi.visit(back, "code" to "evil", "state" to "guessed", "client_id" to "oaiapp_evil").first)
            assertEquals(404, openAi.visit(back.replace("callback", "other"), "state" to said.getValue("state")).first)
            assertEquals(404, openAi.visit(back.replace("127.0.0.1", "localhost"), "code" to "evil", "state" to said.getValue("state")).first)
            openAi.browse(back, "code" to "test-code", "state" to said.getValue("state"), "client_id" to "oaiapp_test")
            true
        }
        assertNull(problem)
        assertEquals("test-code", openAi.forms.single()["code"])
        // The address is gone once it's done.
        assertTrue(runCatching { openAi.visit(openAi.pages.single().getValue("redirect_uri")) }.isFailure)
    }

    @Test
    fun anAnswerFromAnotherServiceIsntUsed() {
        openAi.answeredBy = "https://auth.example.com"
        assertEquals(ChatGptProblem.NEEDS_UPDATE, signIn())
        assertTrue("The code went nowhere", openAi.forms.isEmpty())
        assertNull(store.saved)
    }

    @Test
    fun sayingNoOrHavingNoBrowserChangesNothing() {
        assertEquals(ChatGptProblem.NOT_SIGNED_IN, signIn(openAi.declines))
        assertEquals(ChatGptProblem.NOT_SIGNED_IN, signIn { false })
        assertEquals(ChatGptState.SignedOut, account.state.value)
        assertNull(store.saved)
        assertTrue(openAi.forms.isEmpty())
        assertEquals("Back in Parlance after Cancel too", 1, front)
    }

    @Test
    fun comingBackWithoutFinishingStopsTheWait() = runBlocking {
        val opened = CompletableDeferred<Unit>()
        account.signIn(open = { opened.complete(Unit) }, answered = {}) { throw AssertionError("It never finished") }
        withTimeout(10_000) { opened.await() }
        account.cancel()
        withTimeout(10_000) { account.state.first { it == ChatGptState.SignedOut } }
        // And another try works.
        assertNull(signIn())
    }

    @Test
    fun anIdentityThatDoesntFitIsNeverTrusted() {
        val wrong = listOf<Pair<String, FakeOpenAi.() -> Unit>>(
            "another attempt's" to { claims = { it["nonce"] = "other" } },
            "for another app" to { claims = { it["aud"] = "oaiapp_other" } },
            "from someone else" to { claims = { it["iss"] = "https://auth.example.com" } },
            "too old" to { claims = { it["exp"] = 1_000 } },
            "signed by someone else" to { signsWith = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair() },
        )
        for ((what, change) in wrong) {
            openAi.change()
            assertEquals(what, ChatGptProblem.UNAVAILABLE, signIn())
            assertNull(what, store.saved)
            openAi.claims = {}
        }
    }

    @Test
    fun anAddressAnywhereElseIsNeverUsed() {
        openAi.tokenAddress = "http://127.0.0.2:9/token"
        assertEquals(ChatGptProblem.NO_CONNECTION, signIn())
        openAi.tokenAddress = "${openAi.address}/token"
        openAi.issuerInDocument = "https://auth.example.com"
        assertEquals(ChatGptProblem.NO_CONNECTION, signIn())
        assertTrue("No page was opened", openAi.pages.isEmpty())
    }

    @Test
    fun signingInWithoutThePlanAsksAgainNextTime() {
        openAi.scopes = "openid profile email offline_access"
        assertEquals(ChatGptProblem.NO_PLAN_USE, signIn())
        assertEquals(ChatGptState.NoPlanUse("test@example.com"), account.state.value)
        assertEquals(ChatGptAccess.Refused(ChatGptProblem.NO_PLAN_USE), access())

        openAi.scopes += " resource.invoke chatgpt.tokens.use.direct"
        assertNull(signIn())
        val again = openAi.pages.last()
        assertEquals("The same registration", "oaiapp_test", again["client_id"])
        assertEquals("consent", again["prompt"])
        assertEquals("test@example.com", again["login_hint"])
        assertEquals(openAi.pages.first()["ext_agent_host_id"], again["ext_agent_host_id"])
        assertNull(again["agent_name_hint"])
        assertTrue(account.state.value is ChatGptState.Ready)
    }

    @Test
    fun aSignInWithOnlyHisIdentityIsUnderstood() {
        openAi.identityOnly = true
        assertEquals(ChatGptProblem.NO_PLAN_USE, signIn())
        assertEquals(ChatGptState.NoPlanUse("test@example.com"), account.state.value)
        assertNull(store.saved!!.accessToken)
        openAi.identityOnly = false
        assertNull(signIn())
        assertTrue(account.state.value is ChatGptState.Ready)
    }

    @Test
    fun anotherAccountDoesntTakeOverTheRegistration() {
        assertNull(signIn())
        openAi.claims = { it["sub"] = "test-other-user" }
        assertEquals(ChatGptProblem.NOT_SIGNED_IN, signIn())
        assertEquals("test-user", store.saved!!.subject)
        assertTrue(account.state.value is ChatGptState.Ready)
    }

    @Test
    fun tokensAreRenewedOnceAndSavedBeforeTheyreUsed() = runBlocking {
        assertNull(signIn())
        val first = access() as ChatGptAccess.Granted
        assertEquals("test-access-1", first.token)
        assertEquals("Still good", 1, openAi.forms.size)

        now += 3_600_000
        val together = coroutineScope { List(6) { async(Dispatchers.Default) { account.access() as ChatGptAccess.Granted } }.awaitAll() }
        assertEquals(setOf("test-access-2"), together.map { it.token }.toSet())
        assertEquals("One renewal for all of them", 2, openAi.forms.size)
        assertEquals("test-refresh-1", openAi.forms.last()["refresh_token"])
        assertEquals("test-refresh-2", store.saved!!.refreshToken)

        // OpenAI turned it down although it isn't old: a new one, once.
        assertEquals("test-access-3", (account.access(refused = "test-access-2") as ChatGptAccess.Granted).token)
    }

    @Test
    fun aSignInThatEndedSaysSoAndATroubleForAMomentDoesnt() {
        assertNull(signIn())
        now += 3_600_000
        openAi.tokenAnswers += 503 to """{"error":"temporarily_unavailable"}"""
        assertEquals(ChatGptAccess.Refused(ChatGptProblem.UNAVAILABLE), access())
        assertNotEquals("Nothing is thrown away for that", null, store.saved!!.refreshToken)

        openAi.tokenAnswers += 400 to """{"error":"invalid_grant"}"""
        assertEquals(ChatGptAccess.Refused(ChatGptProblem.SIGN_IN_AGAIN), access())
        assertEquals(ChatGptState.SignInAgain("test@example.com"), account.state.value)
        assertNull(store.saved!!.refreshToken)
        assertNull(store.saved!!.accessToken)
        assertEquals(ChatGptAccess.Refused(ChatGptProblem.SIGN_IN_AGAIN), access())

        assertNull(signIn())
        assertEquals("oaiapp_test", openAi.pages.last()["client_id"])
    }

    @Test
    fun disconnectingEndsItAtOpenAiAndHere() = runBlocking {
        assertNull(signIn())
        account.choose(ChatGptModel("gpt-9.2-astra", "TEST Astra"))
        assertEquals("gpt-9.2-astra", (account.state.value as ChatGptState.Ready).model)
        account.disconnect()
        assertEquals(listOf("test-refresh-1"), openAi.revoked.toList())
        assertNull(store.saved)
        assertEquals(ChatGptState.SignedOut, account.state.value)
        assertEquals(ChatGptAccess.Refused(ChatGptProblem.SIGN_IN_AGAIN), account.access())
    }

    @Test
    fun aConnectionThatCantBeReadIsNoConnection() = runBlocking {
        store.broken = true
        account.refresh()
        assertEquals(ChatGptState.SignedOut, account.state.value)
        assertEquals(ChatGptAccess.Refused(ChatGptProblem.SIGN_IN_AGAIN), account.access())
    }

    @Test
    fun theUsualModelIsTheNewestSol() {
        fun of(vararg slugs: String) = defaultModel(slugs.map { ChatGptModel(it, it) })
        assertEquals("gpt-10-sol", of("gpt-9.10-sol", "gpt-10-sol", "gpt-9.9-sol", "gpt-10-astra"))
        assertEquals("gpt-9.10-sol", of("gpt-9.9-sol", "gpt-9.10-sol"))
        assertEquals("something-else", of("something-else", "gpt-10-astra"))
        assertNull(of())
    }
}
