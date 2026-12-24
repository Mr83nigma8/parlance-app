package app.parlance.feature.keyboardrules

import java.io.File
import java.lang.reflect.Modifier
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static privacy, manifest `<queries>`, and stateless-route checks for `:feature:keyboardrules`. */
class KeyboardRulesPrivacyTest {

    @Test
    fun keyboardRulesRouteIsStatelessAndSerializesWithoutPersonalData() {
        val instanceFields = KeyboardRulesRoute::class.java.declaredFields.filterNot {
            it.isSynthetic || Modifier.isStatic(it.modifiers)
        }
        assertTrue(instanceFields.isEmpty())
        val encoded = Json.encodeToString(KeyboardRulesRoute.serializer(), KeyboardRulesRoute)
        val decoded = Json.decodeFromString(KeyboardRulesRoute.serializer(), encoded)
        assertSame(KeyboardRulesRoute, decoded)
        assertEquals("{}", encoded)
    }

    @Test
    fun manifestUsesLauncherQueriesAndNeverRequestsQueryAllPackages() {
        val manifest = File("src/main/AndroidManifest.xml")
        assertTrue(manifest.isFile)
        val xml = manifest.readText()
        assertTrue(xml.contains("<queries>"))
        assertTrue(xml.contains("android.intent.action.MAIN"))
        assertTrue(xml.contains("android.intent.category.LAUNCHER"))
        assertFalse(xml.contains("QUERY_ALL_PACKAGES"))
    }

    @Test
    fun mainSourcesNeverLogCallNetworkOrUseSavedState() {
        val sourceRoot = File("src/main/kotlin/app/parlance/feature/keyboardrules")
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
            "QUERY_ALL_PACKAGES",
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
