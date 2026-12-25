package app.parlance.core.gateway

import java.util.Base64
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The request and answer of a background cleanup, in the shape Google's documentation gives. */
class BackgroundCleaningTest {
    @Test
    fun thePhotoGoesWithoutBeingStoredAndTheLastPictureComesBack() {
        val body = GeminiJson.parseToJsonElement(BackgroundPrompt.request("test-model", ChatImage("image/jpeg", byteArrayOf(1, 2)))).jsonObject
        assertEquals("false", body["store"].toString())
        assertTrue("exactly as they are" in body["input"].toString())
        fun image(byte: Int) = """{"type":"image","mime_type":"image/png","data":"${Base64.getEncoder().encodeToString(byteArrayOf(byte.toByte()))}"}"""
        val read = BackgroundPrompt.read("""{"steps":[{"type":"thought"},{"type":"model_output","content":[{"type":"text","text":"x"},${image(1)},${image(2)}]}]}""")!!
        assertArrayEquals(byteArrayOf(2), read.bytes)
        assertEquals("image/png", read.mimeType)
        for (bad in listOf("nope", "{}", """{"steps":[{"type":"model_output","content":[{"type":"image","data":"%"}]}]}""")) assertNull(BackgroundPrompt.read(bad))
    }

    @Test
    fun freeTimesGoAlongOnlyAsTimes() {
        val prepared = ReplyRequestBuilder.build(
            listOf(ConversationMessage(Speaker.THEM, "TEST Drinks soon?")), ReplyGoal.MAKE_PLANS, ReplyTone.WARM,
            freeTimes = List(12) { "Saturday $it" },
        )!!
        assertEquals(ReplyLimits.MAX_FREE_TIMES, prepared.freeTimes.size)
        val prompt = ReplyPrompt.build(prepared.messages, prepared.goal, prepared.tone, 3, "abc", freeTimes = prepared.freeTimes)
        assertTrue("Saturday 0; Saturday 1" in prompt.systemInstruction)
    }
}
