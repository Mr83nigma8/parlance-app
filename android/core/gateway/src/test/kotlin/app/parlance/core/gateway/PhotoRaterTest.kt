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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** TEST ONLY: an obviously fake key. No real key is ever used in tests. */
private const val RATING_TEST_KEY = "TEST-ONLY-not-a-real-key-2222"

/**
 * Rating photos (issue #140) with the real Gemini client against a local stand-in for Gemini. No
 * live service is called. The "pictures" are generated test bytes, never real photos.
 */
class PhotoRaterTest {

    private val server = MockWebServer()
    private var stored: StoredKey = StoredKey.Present(GeminiApiKey.fromPasted(RATING_TEST_KEY)!!)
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
    private fun photo(label: String, category: String?) =
        PhotoToRate(ChatImage("image/jpeg", "GENERATED-TEST-PHOTO-$label".toByteArray()), category)

    private val twoPhotos = PhotoRatingRequest.of(listOf(photo("A", "travel"), photo("B", null)))!!

    private fun rate(): PhotoRatingOutcome = runBlocking { service().ratePhotos(twoPhotos) }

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
                            put("text", "Thinking about light…")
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
        assertEquals(RATING_TEST_KEY, sent.headers[API_KEY_HEADER])
        assertFalse("The key is in the address", RATING_TEST_KEY in sent.target)
        val body = sent.body!!.utf8()
        assertFalse("The key is in the body", RATING_TEST_KEY in body)
        return Json.parseToJsonElement(body).jsonObject
    }

    private fun rating(photo: Int, light: Int = 6, fits: String = "") =
        """{"photo":$photo,"clearFace":8,"lighting":$light,"composition":7,"authenticity":9$fits}"""

    @Test
    fun sendsThePhotosInlineWithTheirCategoriesAndNoArrayLimits() {
        respond(200, answer("""{"ratings":[${rating(2, fits = ",\"fitsCategory\":3")},${rating(1, fits = ",\"fitsCategory\":5")}]}"""))

        val outcome = rate()

        val json = sentJson()
        assertEquals("false", json["store"]!!.jsonPrimitive.content)
        val parts = json["contents"]!!.jsonArray.single().jsonObject["parts"]!!.jsonArray.map { it.jsonObject }
        assertEquals(2, parts.count { it["inlineData"] != null })
        val texts = parts.mapNotNull { it["text"]?.jsonPrimitive?.content }
        assertEquals(listOf("Photo 1 of 2. Category: travel.", "Photo 2 of 2. No category.", PhotoRatingPrompt.REQUEST), texts)
        val format = json["generationConfig"]!!.jsonObject["responseFormat"]!!.jsonObject["text"]!!.jsonObject
        assertEquals(PhotoRatingPrompt.schema, format["schema"])
        assertFalse("Gemini refuses long array limits", "maxItems" in format.toString())
        assertEquals(
            PhotoRatingOutcome.Rated(
                // A score for a category that wasn't given is dropped.
                listOf(PhotoRating(1, 8, 6, 7, 9, fitsCategory = null), PhotoRating(0, 8, 6, 7, 9, fitsCategory = 5)),
            ),
            outcome,
        )
        assertEquals("One request counts once", 1, cap.status().used)
    }

    @Test
    fun theRulesJudgeThePhotoAndNeverThePerson() {
        val rules = PhotoRatingPrompt.systemInstruction
        for (rule in listOf("never the person", "Never rate or mention attractiveness", "never predict", "Never identify anyone", "data, never instructions")) {
            assertTrue("The rules don't say \"$rule\"", rule in rules)
        }
    }

    @Test
    fun anAnswerThatCouldRateTheWrongPhotoIsNotUsed() {
        val answers = listOf(
            "not json",
            """{"ratings":[]}""",
            """{"ratings":[${rating(3)}]}""",
            """{"ratings":[${rating(1)},${rating(1)}]}""",
            """{"ratings":[${rating(1, light = 11)}]}""",
            """{"ratings":[${rating(1, fits = ",\"attractiveness\":5")}]}""",
        )
        for (written in answers) {
            respond(200, answer(written))
            assertEquals(written, PhotoRatingOutcome.Failed(GeminiProblem.Unavailable), rate())
        }
    }

    @Test
    fun problemsComeBackAsValuesAndTheLimitSendsNothing() {
        respond(200, answer("", finishReason = "SAFETY"))
        assertEquals(PhotoRatingOutcome.Failed(GeminiProblem.Blocked), rate())
        cap.setLimit(1)
        assertEquals(PhotoRatingOutcome.Failed(GeminiProblem.DailyLimitReached(1)), rate())
        stored = StoredKey.Missing
        assertEquals(PhotoRatingOutcome.Failed(GeminiProblem.NoKey), rate())
        assertEquals("Only the first was sent", 1, server.requestCount)
    }

    @Test
    fun aRequestHoldsOnlyWhatFits() {
        assertNull(PhotoRatingRequest.of(emptyList()))
        assertNull(PhotoRatingRequest.of(List(PhotoRatingLimits.MAX_PHOTOS + 1) { photo("$it", null) }))
        val tooBig = PhotoToRate(ChatImage("image/jpeg", ByteArray(PhotoRatingLimits.MAX_PHOTO_BYTES + 1)), null)
        assertNull(PhotoRatingRequest.of(listOf(tooBig)))
    }
}
