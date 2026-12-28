package app.parlance.feature.assist

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Checks of Parlance Assist's own code, manifest and accessibility settings (issue #47). The app has
 * the internet permission for Gemini, so this module must have no network code of its own: it never
 * logs, stores or sends what it reads, asks Android for no events, and only reads. Gradle runs tests
 * from the module's folder.
 */
class AssistPrivacyTest {

    private val sources: Map<String, String> = File("src/main/kotlin").walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.name to it.readText() }

    private fun filesMentioning(pattern: Regex): List<String> =
        sources.filterValues { pattern.containsMatchIn(it) }.keys.sorted()

    private fun xml(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File(path)).documentElement

    private val manifest = xml("src/main/AndroidManifest.xml")

    private fun element(tag: String, name: String): Element {
        val elements = manifest.getElementsByTagName(tag)
        return (0 until elements.length).map { elements.item(it) as Element }
            .single { it.getAttributeNS(ANDROID, "name") == name }
    }

    @Test
    fun theAssistCodeIsChecked() {
        val expected = listOf(
            "AccessibilityCamera.kt", "AssistAccessibilityService.kt", "AssistReader.kt", "BubbleController.kt", "BubblePictures.kt",
            "NodeSnapshot.kt", "PictureRun.kt", "ScreenCaptureService.kt",
        )
        assertTrue(sources.keys.toString(), sources.keys.containsAll(expected))
    }

    @Test
    fun nothingIsLoggedOrPrinted() {
        assertEquals(emptyList<String>(), filesMentioning(Regex("""\bLog\.|println\(|printStackTrace|Timber""")))
    }

    @Test
    fun nothingGoesOnline() {
        val network = Regex("""java\.net|javax\.net|okhttp|HttpURLConnection|Socket\b|\bURL\(|ktor|retrofit|WebView|gateway""", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), filesMentioning(network))
    }

    @Test
    fun theManifestAsksForNoInternetAccess() {
        val permissions = manifest.getElementsByTagName("uses-permission")
        val names = (0 until permissions.length).map { (permissions.item(it) as Element).getAttributeNS(ANDROID, "name") }.sorted()

        assertEquals(
            listOf(
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
                "android.permission.SYSTEM_ALERT_WINDOW",
            ),
            names,
        )
    }

    @Test
    fun onlyTheBubblesFourSwitchesAndChatAreasAreStored() {
        val storage = Regex("""getSharedPreferences|FileOutputStream|openFileOutput|\.edit\(|DataStore|openOrCreateDatabase|\bRoom\b""")
        assertEquals(listOf("BubblePrefs.kt", "ChatFrameStore.kt"), filesMentioning(storage))
        fun writes(file: String) = Regex("""\.put\w+\(([^)]*\)?)\)""").findAll(sources.getValue(file)).map { it.groupValues[1] }.toList()
        assertEquals(listOf("HIDDEN, hidden", "FULL_SCREEN, !beside", "WORDS_ONLY, !pictures", "UNCHECKED, straight"), writes("BubblePrefs.kt"))
        // A chat area: its key (the screen, and the app's package or the website's domain) and the rectangle (issue #61).
        assertEquals(listOf("key.storageName, frame.encode()"), writes("ChatFrameStore.kt"))
    }

    @Test
    fun aBrowsersAddressBarGivesOnlyTheWebsitesDomain() {
        // The address bar is the one box the reader looks into, and only through BrowserSites.siteOf.
        val service = sources.getValue("AssistAccessibilityService.kt")
        val reads = Regex("""\w+\.text\b[^\n]*""").findAll(service).map { it.value.trim() }.toList()
        assertEquals(1, reads.size)
        assertTrue(reads.single(), reads.single().startsWith("bar.text?.let { BrowserSites.siteOf("))
        assertTrue("Never while it's being typed in", "if (bar.isPassword || bar.isFocused) continue" in service)
    }

    @Test
    fun whatIsReadNeverTravelsInAnIntentOrSavedState() {
        val extras = sources.flatMap { (name, text) ->
            Regex("""putExtra\(([^)]*)\)""").findAll(text).map { "$name: ${it.groupValues[1]}" }.toList()
        }
        // Only Android's own screen-sharing consent goes to the screenshot service.
        assertEquals(
            listOf("ScreenCaptureService.kt: EXTRA_RESULT_CODE, resultCode", "ScreenCaptureService.kt: EXTRA_CONSENT, consent"),
            extras,
        )
        assertEquals(emptyList<String>(), filesMentioning(Regex("""onSaveInstanceState|Bundle\(|ClipboardManager|setPrimaryClip""")))
        // Only a chat area's key and rectangle are ever written as text (see above).
        assertEquals(listOf("ChatFrameStore.kt"), filesMentioning(Regex("""putString""")))
    }

    @Test
    fun theReaderOnlyReads() {
        // No acting on other apps, and no way to ask for events while running.
        val acting = Regex("""performAction|performGlobalAction|dispatchGesture|takeScreenshot|setServiceInfo|serviceInfo\s*=|setText\(""")
        val reader = listOf("AssistAccessibilityService.kt", "NodeSnapshot.kt", "ChatExtractor.kt")
        assertEquals(emptyList<String>(), reader.filter { acting.containsMatchIn(sources.getValue(it)) })
        assertTrue(
            "The service must ignore events",
            sources.getValue("AssistAccessibilityService.kt").contains("override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit"),
        )
    }

    /** Pictures of another app start only with his tap on the bubble, and only one place can take them. */
    @Test
    fun picturesAreTakenOnlyFromOneTapToTheNext() {
        assertEquals(listOf("AccessibilityCamera.kt"), filesMentioning(Regex("""takeScreenshot""")))
        fun callers(call: String) = sources.filterValues { call in it }.keys.sorted()
        assertEquals(listOf("BubblePictures.kt"), callers("AccessibilityCamera(service"))
        assertEquals("Only the bubble's own tap starts them", listOf("AssistReader.kt"), callers("BubblePictures.start("))
        assertEquals(listOf("BubbleController.kt"), callers("AssistReader.readFromBubble("))
        assertTrue("setOnClickListener { AssistReader.readFromBubble(ctx) }" in sources.getValue("BubbleController.kt"))
        // Turning the bubble or screen reading off ends them.
        assertEquals(
            listOf("AssistAccessibilityService.kt", "AssistReader.kt", "AssistSetup.kt", "BubbleController.kt"),
            callers("BubblePictures.cancel()"),
        )
    }

    @Test
    fun theReaderAsksForNoEventsAndCannotAct() {
        val config = xml("src/main/res/xml/assist_accessibility_service.xml")
        val attributes = (0 until config.attributes.length).map { config.attributes.item(it).localName }.toSet()

        assertFalse("No events in the background", "accessibilityEventTypes" in attributes)
        assertEquals("true", config.getAttributeNS(ANDROID, "canRetrieveWindowContent"))
        // The only abilities it asks for (pictures: owner request, 2026-12-27): no gestures, keys or touch exploration.
        assertEquals(setOf("canRetrieveWindowContent", "canTakeScreenshot"), attributes.filter { it.startsWith("can") }.toSet())
    }

    @Test
    fun onlyAndroidCanBindTheReaderAndTheRestIsPrivate() {
        val reader = element("service", "app.parlance.feature.assist.AssistAccessibilityService")
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", reader.getAttributeNS(ANDROID, "permission"))

        val capture = element("service", "app.parlance.feature.assist.ScreenCaptureService")
        assertEquals("false", capture.getAttributeNS(ANDROID, "exported"))
        assertEquals("mediaProjection", capture.getAttributeNS(ANDROID, "foregroundServiceType"))

        val consent = element("activity", "app.parlance.feature.assist.ScreenshotConsentActivity")
        assertEquals("false", consent.getAttributeNS(ANDROID, "exported"))
        assertEquals("", consent.getAttributeNS(ANDROID, "taskAffinity"))
        assertTrue(consent.hasAttributeNS(ANDROID, "taskAffinity"))
    }

    @Test
    fun mlKitsUsageMetricsHaveNoWayOut() {
        val discovery = element("service", "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery")
        assertEquals("remove", discovery.getAttributeNS(TOOLS, "node"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val TOOLS = "http://schemas.android.com/tools"
    }
}
