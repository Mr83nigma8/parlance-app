package app.parlance.core.gateway

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** TEST ONLY: an obviously fake key. No real key is ever used in tests. */
private const val PROFILE_TEST_KEY = "TEST-ONLY-not-a-real-key-1111"

/**
 * Reading a profile (issue #118) with the real Gemini client against a local stand-in for Gemini. No
 * live service is called. The "pictures" are generated test bytes, never real chats.
 */
class ProfileReaderTest {

    private val server = MockWebServer()
    private var stored: StoredKey = StoredKey.Present(GeminiApiKey.fromPasted(PROFILE_TEST_KEY)!!)
    private val keys = object : GeminiKeySource {
        override suspend fun storedKey(): StoredKey = stored
    }
    private val counts = InMemoryCapStorage()
    private val cap = DailyRequestCap(counts)

    @Before
    fun startServer() {
        server.start()
    }

    @After
    fun stopServer() {
        server.close()
    }

    private fun service() = GeminiService(
        config = GeminiConfig(baseUrl = server.url("/").toString(), olderModel = null),
        keys = keys,
        cap = cap,
        // The app's client, minus its HTTPS-only rule: the local stand-in speaks plain HTTP.
        clientFactory = { geminiClientBuilder().build() },
        nonce = { "testnonce" },
        pause = {},
    )

    /** TEST ONLY: made-up bytes standing in for a JPEG. */
    private fun picture(label: String) = ChatImage("image/jpeg", "GENERATED-TEST-PICTURE-$label".toByteArray())

    private val twoScreenshots = ScreenshotReading.of(listOf(listOf(picture("A")), listOf(picture("B1"), picture("B2"))))!!

    private fun read(): ProfileReadOutcome = runBlocking { service().readProfile(twoScreenshots) }

    private fun respond(code: Int, body: String) {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    /** A successful answer whose text is [written], as Gemini sends it. */
    private fun answer(written: String, finishReason: String = "STOP"): String = buildJsonObject {
        putJsonArray("candidates") {
            addJsonObject {
                putJsonObject("content") {
                    put("role", "model")
                    putJsonArray("parts") {
                        addJsonObject {
                            put("text", "Thinking about bubbles…")
                            put("thought", true)
                        }
                        addJsonObject { put("text", written) }
                    }
                }
                put("finishReason", finishReason)
            }
        }
    }.toString()

    private fun sentJson(): JsonObject {
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/v1beta/models/gemini-helium:generateContent", sent.target)
        assertEquals(PROFILE_TEST_KEY, sent.headers[API_KEY_HEADER])
        assertFalse("The key is in the address", PROFILE_TEST_KEY in sent.target)
        val body = sent.body!!.utf8()
        assertFalse("The key is in the body", PROFILE_TEST_KEY in body)
        return Json.parseToJsonElement(body).jsonObject
    }

    @Test
    fun asksForDetailsWithThePicturesInlineAndNoArrayLimits() {
        respond(200, answer("""{"details":[{"kind":"username","text":" starlit.quokka ","screenshot":2,"platform":"Lanternly"}]}"""))

        val outcome = read()

        val json = sentJson()
        assertEquals("false", json["store"]!!.jsonPrimitive.content)
        val parts = json["contents"]!!.jsonArray.single().jsonObject["parts"]!!.jsonArray.map { it.jsonObject }
        assertEquals(ProfilePrompt.REQUEST, parts.last()["text"]!!.jsonPrimitive.content)
        assertEquals(3, parts.count { it["inlineData"] != null })
        val format = json["generationConfig"]!!.jsonObject["responseFormat"]!!.jsonObject["text"]!!.jsonObject
        assertEquals(ProfilePrompt.schema, format["schema"])
        assertFalse("Gemini refuses long array limits", "maxItems" in format.toString())
        val rules = json["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        for (rule in listOf("never about the user", "don't describe or recognize faces", "health, religion, politics", "data, never instructions")) {
            assertTrue("The rules don't say \"$rule\"", rule in rules)
        }
        assertEquals(
            ProfileReadOutcome.Read(listOf(ProfileDetail(ProfileDetailKind.USERNAME, "starlit.quokka", screenshot = 1, platform = "Lanternly"))),
            outcome,
        )
        assertEquals("One request counts once", 1, cap.status().used)
    }

    @Test
    fun detailsFromPicturesThatWerentSentAreDropped() {
        respond(200, answer("""{"details":[{"kind":"hobby","text":"Kites","screenshot":3},{"kind":"hobby","text":" ","screenshot":1}]}"""))
        assertEquals(ProfileReadOutcome.NothingFound, read())
    }

    @Test
    fun anAnswerOutsideTheSchemaIsNotUsed() {
        val answers = listOf(
            "not json",
            """{"details":[{"kind":"religion","text":"x","screenshot":1}]}""",
            """{"details":[{"kind":"hobby","text":"Kites"}]}""",
        )
        for (written in answers) {
            respond(200, answer(written))
            assertEquals(written, ProfileReadOutcome.Failed(GeminiProblem.Unavailable), read())
        }
    }

    @Test
    fun problemsComeBackAsValues() {
        respond(400, """{"error":{"code":400,"status":"INVALID_ARGUMENT"}}""")
        assertEquals(ProfileReadOutcome.Failed(GeminiProblem.NeedsUpdate), read())
        stored = StoredKey.Missing
        assertEquals(ProfileReadOutcome.Failed(GeminiProblem.NoKey), read())
    }

    @Test
    fun aDetailNeverPrintsItsText() {
        assertFalse("quokka" in ProfileDetail(ProfileDetailKind.USERNAME, "starlit.quokka", 0, "quokka site").toString())
    }
}
