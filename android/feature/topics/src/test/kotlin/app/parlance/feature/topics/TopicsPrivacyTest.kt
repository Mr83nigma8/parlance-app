package app.parlance.feature.topics

import java.io.File
import java.lang.reflect.Modifier
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static privacy and stateless-route checks for `:feature:topics`. */
class TopicsPrivacyTest {

    @Test
    fun topicsRouteIsStatelessAndSerializesWithoutPersonalData() {
        val instanceFields = TopicsRoute::class.java.declaredFields.filterNot {
            it.isSynthetic || Modifier.isStatic(it.modifiers)
        }
        assertTrue(instanceFields.isEmpty())
        val encoded = Json.encodeToString(TopicsRoute.serializer(), TopicsRoute)
        val decoded = Json.decodeFromString(TopicsRoute.serializer(), encoded)
        assertSame(TopicsRoute, decoded)
        assertEquals("{}", encoded)
    }

    @Test
    fun mainSourcesNeverLogCallNetworkOrUseSavedState() {
        val sourceRoot = File("src/main/kotlin/app/parlance/feature/topics")
        assertTrue(sourceRoot.isDirectory)

        val forbidden = listOf(
            "android.util.Log",
            "Log.d(",
            "Log.i(",
            "Log.w(",
            "Log.e(",
            "println(",
            "Timber.",
            "SavedStateHandle",
            "rememberSaveable",
            "HttpURLConnection",
            "okhttp3",
            "retrofit2",
            "core.gateway",
            "Gemini",
        )

        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val code = file.readText()
                .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
                .replace(Regex("//.*"), "")
            for (token in forbidden) {
                assertFalse("${file.name} must not reference '$token'", code.contains(token))
            }
        }
    }
}
