package app.parlance.feature.keyboard

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Checks of Parlance Keyboard's own code and manifest (issue #27): it never logs, stores or sends
 * text, and never reads what's already in a box. Gradle runs tests from the module's folder.
 */
class KeyboardPrivacyTest {

    private val sources: Map<String, String> = File("src/main/kotlin").walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.name to it.readText() }

    private fun filesMentioning(pattern: Regex): List<String> =
        sources.filterValues { pattern.containsMatchIn(it) }.keys.sorted()

    @Test
    fun theKeyboardsCodeIsChecked() {
        assertTrue(sources.keys.toString(), "ParlanceKeyboardService.kt" in sources && "KeyboardSession.kt" in sources)
    }

    @Test
    fun nothingIsLoggedOrPrinted() {
        assertEquals(emptyList<String>(), filesMentioning(Regex("""\bLog\.|println\(|printStackTrace|Timber""")))
    }

    @Test
    fun nothingGoesOnline() {
        assertEquals(emptyList<String>(), filesMentioning(Regex("""java\.net|okhttp|HttpURLConnection|Socket\b""")))
    }

    @Test
    fun theTextInABoxIsNeverRead() {
        val reads = Regex(
            """getTextBeforeCursor|getTextAfterCursor|getSelectedText|getExtractedText|getSurroundingText|""" +
                """getInitialTextBeforeCursor|getInitialSelectedText|getInitialTextAfterCursor|getInitialSurroundingText""",
        )
        assertEquals(emptyList<String>(), filesMentioning(reads))
    }

    @Test
    fun onlyTheMainKeyboardsIdIsStored() {
        assertEquals(listOf("KeyboardSetup.kt"), filesMentioning(Regex("""getSharedPreferences|FileOutputStream|openFileOutput|\.edit\(""")))
        val writes = Regex("""\.put\w+\(([^)]*)\)""").findAll(sources.getValue("KeyboardSetup.kt")).map { it.groupValues[1] }.toList()
        assertEquals(listOf("MAIN_KEYBOARD_ID, id"), writes)
    }

    @Test
    fun theManifestAsksForNoPermissionsAndCanListThePhonesKeyboards() {
        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement

        assertEquals(0, manifest.getElementsByTagName("uses-permission").length)
        val queries = manifest.getElementsByTagName("queries").item(0) as Element
        val action = queries.getElementsByTagName("action").item(0) as Element
        assertEquals("android.view.InputMethod", action.getAttributeNS(ANDROID, "name"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
