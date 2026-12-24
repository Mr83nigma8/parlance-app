package app.parlance.feature.insights

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static privacy and stateless-route checks for `:feature:insights`. */
class InsightsPrivacyTest {

    @Test
    fun insightsRouteIsStatelessAndSerializesWithoutPersonalData() {
        val instanceFields = InsightsRoute::class.java.declaredFields.filterNot {
            it.isSynthetic || java.lang.reflect.Modifier.isStatic(it.modifiers)
        }
        assertTrue("InsightsRoute must hold no instance fields", instanceFields.isEmpty())
        val encoded = Json.encodeToString(InsightsRoute.serializer(), InsightsRoute)
        val decoded = Json.decodeFromString(InsightsRoute.serializer(), encoded)
        assertSame(InsightsRoute, decoded)
        assertEquals("{}", encoded)
    }

    @Test
    fun mainSourcesNeverLogSendOverNetworkOrPersistToSavedState() {
        val sourceRoot = File("src/main/kotlin/app/parlance/feature/insights")
        assertTrue("Expected source root at ${sourceRoot.absolutePath}", sourceRoot.isDirectory)

        val kotlinFiles = sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(kotlinFiles.isNotEmpty())

        val forbidden = listOf(
            "android.util.Log",
            "Log.d(",
            "Log.i(",
            "Log.w(",
            "Log.e(",
            "Log.v(",
            "println(",
            "Timber.",
            "SavedStateHandle",
            "rememberSaveable",
            "ClipboardManager",
            "HttpURLConnection",
            "okhttp3",
            "retrofit2",
            "core.gateway",
            "Gemini",
        )

        for (file in kotlinFiles) {
            val codeWithoutComments = file.readText()
                .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
                .replace(Regex("//.*"), "")
            for (token in forbidden) {
                assertFalse(
                    "${file.name} must not reference '$token'",
                    codeWithoutComments.contains(token),
                )
            }
        }
    }
}
