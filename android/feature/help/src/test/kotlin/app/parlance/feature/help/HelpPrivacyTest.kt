package app.parlance.feature.help

import java.io.File
import java.lang.reflect.Modifier
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static offline, no-screenshots, no-logging, and stateless-route checks for `:feature:help`. */
class HelpPrivacyTest {

    @Test
    fun helpRouteIsStatelessAndSerializesWithoutPersonalData() {
        val instanceFields = HelpRoute::class.java.declaredFields.filterNot {
            it.isSynthetic || Modifier.isStatic(it.modifiers)
        }
        assertTrue(instanceFields.isEmpty())
        val encoded = Json.encodeToString(HelpRoute.serializer(), HelpRoute)
        val decoded = Json.decodeFromString(HelpRoute.serializer(), encoded)
        assertSame(HelpRoute, decoded)
        assertEquals("{}", encoded)
    }

    @Test
    fun mainSourcesAndResourcesStayCompletelyOfflineWithNoScreenshotsOrLogging() {
        val sourceRoot = File("src/main/kotlin/app/parlance/feature/help")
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
            "http://",
            "https://",
            "WebView",
            "Bitmap",
        )

        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val code = file.readText()
                .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
                .replace(Regex("//.*"), "")
            for (token in forbidden) {
                assertFalse("${file.name} must not reference '$token'", code.contains(token))
            }
        }

        // Verify no raster screenshots or images exist under res/
        val resRoot = File("src/main/res")
        val rasterExtensions = setOf("png", "jpg", "jpeg", "webp", "gif")
        val rasterFiles = resRoot.walkTopDown().filter { it.isFile && it.extension.lowercase() in rasterExtensions }.toList()
        assertTrue("Help module must not bundle screenshots or raster images: $rasterFiles", rasterFiles.isEmpty())
    }
}
