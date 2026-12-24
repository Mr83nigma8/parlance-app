package app.parlance.feature.makeover

import java.io.File
import java.lang.reflect.Modifier
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static privacy and stateless-route checks for `:feature:makeover`. */
class MakeoverPrivacyTest {

    @Test
    fun makeoverRouteIsStatelessAndSerializesWithoutPersonalData() {
        val instanceFields = MakeoverRoute::class.java.declaredFields.filterNot {
            it.isSynthetic || Modifier.isStatic(it.modifiers)
        }
        assertTrue(instanceFields.isEmpty())
        val encoded = Json.encodeToString(MakeoverRoute.serializer(), MakeoverRoute)
        val decoded = Json.decodeFromString(MakeoverRoute.serializer(), encoded)
        assertSame(MakeoverRoute, decoded)
        assertEquals("{}", encoded)
    }

    @Test
    fun mainSourcesNeverLogCallNetworkReadPhotosModuleOrUseSavedState() {
        val sourceRoot = File("src/main/kotlin/app/parlance/feature/makeover")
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
            "feature.photos",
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
