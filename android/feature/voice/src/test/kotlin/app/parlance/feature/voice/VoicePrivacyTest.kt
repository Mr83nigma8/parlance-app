package app.parlance.feature.voice

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level privacy verification for `:feature:voice` (issue #142): no logging, no network or
 * Gemini calls, no Android saved-state storage of personal text, and a stateless [VoiceRoute].
 */
class VoicePrivacyTest {

    private val sources: Map<String, String> = File("src/main/kotlin").walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.name to it.readText() }

    private fun filesMatching(pattern: Regex): List<String> =
        sources.filterValues { pattern.containsMatchIn(it) }.keys.sorted()

    @Test
    fun mainVoiceSourcesAreChecked() {
        assertTrue(
            sources.keys.toString(),
            sources.keys.containsAll(
                listOf("VoiceData.kt", "VoiceFileImport.kt", "VoiceRoute.kt", "VoiceScreen.kt", "VoiceStore.kt", "VoiceSummary.kt", "VoiceViewModel.kt"),
            ),
        )
    }

    @Test
    fun nothingIsLoggedOrPrinted() {
        assertEquals(emptyList<String>(), filesMatching(Regex("""\bLog\.|println\(|printStackTrace|Timber""")))
    }

    @Test
    fun nothingUsesNetworkOrGeminiDirectly() {
        val network = Regex("""java\.net|javax\.net|okhttp|HttpURLConnection|Socket\b|\bURL\(|ktor|retrofit|WebView|core\.gateway|GeminiService""", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), filesMatching(network))
    }

    @Test
    fun nothingPutsPersonalTextInSavedStateOrClipboard() {
        val forbidden = Regex("""SavedStateHandle|rememberSaveable|onSaveInstanceState|putExtra\(|ClipboardManager|setPrimaryClip""")
        assertEquals(emptyList<String>(), filesMatching(forbidden))
    }

    @Test
    fun voiceRouteHoldsNoFieldsInSavedState() {
        val nonStaticFields = VoiceRoute::class.java.declaredFields.filter {
            it.name != "INSTANCE" && !it.isSynthetic && !it.name.startsWith("$")
        }
        assertTrue("VoiceRoute must hold no personal fields: $nonStaticFields", nonStaticFields.isEmpty())
    }
}
