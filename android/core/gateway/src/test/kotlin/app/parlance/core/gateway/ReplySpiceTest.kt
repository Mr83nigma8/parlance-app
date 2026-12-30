package app.parlance.core.gateway

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How much heat a reply asks for, and who never gets any. TEST DATA: invented chats and a fake key. */
class ReplySpiceTest {

    private fun them(text: String) = ConversationMessage(Speaker.THEM, text)
    private fun me(text: String) = ConversationMessage(Speaker.ME, text)

    private fun build(
        spice: ReplySpice,
        messages: List<ConversationMessage> = listOf(them("TEST Can't stop thinking about Friday")),
        goal: ReplyGoal = ReplyGoal.FLIRT,
        draft: String? = null,
        facts: List<ProfileFact> = emptyList(),
        fromProfile: Boolean = false,
    ) = ReplyRequestBuilder.build(
        messages, goal, ReplyTone.PLAYFUL,
        profileFacts = facts, allowOpenerWithoutChat = true, draft = draft, fromProfile = fromProfile, spice = spice,
    )!!

    private fun rules(request: PreparedReplyRequest) = ReplyPrompt.build(
        request.messages, request.goal, request.tone, request.count, "abc123",
        profileFacts = request.profileFacts, draft = request.draft, fromProfile = request.fromProfile, spice = request.spice,
    ).systemInstruction

    @Test
    fun heatOnlyGoesWhereItFits() {
        assertEquals(ReplySpice.HOT, build(ReplySpice.HOT).spice)
        for (goal in listOf(ReplyGoal.CLARIFY, ReplyGoal.SMOOTH_THINGS_OVER, ReplyGoal.END_KINDLY)) {
            assertEquals(goal.name, ReplySpice.OFF, build(ReplySpice.HOT, goal = goal).spice)
        }
        // Nobody asked for a hot first message, or a hot second one before they've answered.
        assertEquals(ReplySpice.WARM_UP, build(ReplySpice.HOT, messages = emptyList()).spice)
        assertEquals(ReplySpice.WARM_UP, build(ReplySpice.HOT, messages = listOf(me("TEST Hi"))).spice)
        assertEquals("His own words are his to heat up", ReplySpice.HOT, build(ReplySpice.HOT, messages = emptyList(), draft = "TEST See you Friday").spice)
    }

    @Test
    fun everyLevelStaysSuggestiveAndFollowsTheirLead() {
        val off = rules(build(ReplySpice.OFF))
        assertFalse("Spice:" in off)
        for (spice in listOf(ReplySpice.WARM_UP, ReplySpice.HOT)) {
            val rules = rules(build(spice))
            assertTrue("Spice:" in rules)
            assertTrue("Stay suggestive, never graphic" in rules)
            assertTrue("Follow the other person's lead" in rules)
            assertTrue("Goal: flirt." in rules)
        }
        assertTrue("steamy" in rules(build(ReplySpice.HOT)))
        assertFalse("steamy" in rules(build(ReplySpice.WARM_UP)))
        assertTrue("say nothing sexual" in rules(build(ReplySpice.HOT, messages = emptyList())))
        assertTrue("with the same meaning" in rules(build(ReplySpice.HOT, draft = "TEST See you Friday")))
    }

    @Test
    fun aCouplesProfileIsWrittenToBoth() {
        val profile = build(ReplySpice.OFF, emptyList(), ReplyGoal.KEEP_IT_GOING, facts = listOf(ProfileFact("note", "TEST We love salsa nights")), fromProfile = true)
        assertTrue("write to both of them" in rules(profile))
        assertFalse("write to both of them" in rules(build(ReplySpice.OFF)))
    }

    @Test
    fun geminiIsToldToWriteNothingForSomeoneUnder18ExceptAKindEnding() {
        assertTrue("under 18, write nothing" in rules(build(ReplySpice.OFF)))
        assertFalse("under 18" in rules(build(ReplySpice.OFF, goal = ReplyGoal.END_KINDLY)))
    }

    @Test
    fun whoSaysTheyreUnder18IsNoticedOnThePhone() {
        assertTrue(build(ReplySpice.OFF, listOf(them("TEST hey"), them("I'm 16 btw"))).showsUnder18)
        assertFalse("He said it about himself, long ago", build(ReplySpice.OFF, listOf(me("I'm 16"), them("TEST ha"))).showsUnder18)
        val line = listOf(ProfileFact("note", "Robin, 17"))
        assertTrue(build(ReplySpice.OFF, emptyList(), facts = line, fromProfile = true).showsUnder18)
        assertFalse("Not from a profile: it could be their sister", build(ReplySpice.OFF, facts = line).showsUnder18)
    }

    // ---- With a stand-in for Gemini ----

    private fun answer(written: String): String = buildJsonObject {
        putJsonArray("candidates") {
            addJsonObject {
                put("finishReason", "STOP")
                putJsonObject("content") { putJsonArray("parts") { addJsonObject { put("text", written) } } }
            }
        }
    }.toString()

    private fun ask(request: PreparedReplyRequest, written: String): Pair<ReplyOutcome, Int> = MockWebServer().use { server ->
        server.start()
        server.enqueue(MockResponse.Builder().code(200).body(answer(written)).build())
        val service = GeminiService(
            config = GeminiConfig(baseUrl = server.url("/").toString(), olderModel = null),
            keys = object : GeminiKeySource {
                override suspend fun storedKey(): StoredKey = StoredKey.Present(GeminiApiKey.fromPasted("TEST-ONLY-not-a-real-key-0227")!!)
            },
            cap = DailyRequestCap(InMemoryCapStorage()),
            clientFactory = { geminiClientBuilder().build() },
            nonce = { "spicenonce" },
            pause = {},
        )
        runBlocking { service.suggestReplies(request) } to server.requestCount
    }

    @Test
    fun aChatWithSomeoneUnder18NeverLeavesThePhoneUnlessItsToEndIt() {
        val chat = listOf(them("I'm 16 btw"))
        val one = """{"suggestions":[{"text":"TEST Take care!","why":"Kind and clear."}]}"""

        assertEquals(ReplyOutcome.Under18 to 0, ask(build(ReplySpice.OFF, chat), one))

        val (ending, sent) = ask(build(ReplySpice.OFF, chat, ReplyGoal.END_KINDLY), one)
        assertTrue(ending is ReplyOutcome.Suggestions)
        assertEquals(1, sent)
    }

    @Test
    fun anEmptyAnswerMeansGeminiWontWriteThese() {
        assertEquals(ReplyOutcome.Blocked to 1, ask(build(ReplySpice.HOT), """{"suggestions":[]}"""))
    }
}
