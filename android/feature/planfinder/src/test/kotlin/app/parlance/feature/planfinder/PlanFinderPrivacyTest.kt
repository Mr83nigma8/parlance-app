package app.parlance.feature.planfinder

import java.io.File
import java.lang.reflect.Modifier
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static privacy, no-storage, and stateless-route checks for `:feature:planfinder`. */
class PlanFinderPrivacyTest {

    @Test
    fun planFinderRouteIsStatelessAndSerializesWithoutPersonalData() {
        val instanceFields = PlanFinderRoute::class.java.declaredFields.filterNot {
            it.isSynthetic || Modifier.isStatic(it.modifiers)
        }
        assertTrue(instanceFields.isEmpty())
        val encoded = Json.encodeToString(PlanFinderRoute.serializer(), PlanFinderRoute)
        val decoded = Json.decodeFromString(PlanFinderRoute.serializer(), encoded)
        assertSame(PlanFinderRoute, decoded)
        assertEquals("{}", encoded)
    }

    @Test
    fun mainSourcesNeverLogPersistToDiskAskCalendarPermissionOrUseNetwork() {
        val sourceRoot = File("src/main/kotlin/app/parlance/feature/planfinder")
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
            "FileOutputStream",
            "SharedPreferences",
            "READ_CALENDAR",
            "WRITE_CALENDAR",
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
