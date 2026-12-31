package app.parlance.feature.help

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies every feature page and troubleshooting entry in [HelpGuide] (issue #191):
 * - Every [HelpTarget] has exactly one guide page with 3 to 5 steps.
 * - All seven required troubleshooting problems exist.
 * - EVERY button named in the guide exists verbatim in that feature module's `strings.xml`, so
 *   renaming or removing a real button fails this test immediately.
 */
class HelpButtonVerificationTest {

    private val quotedLabelRegex = Regex("\"([^\"]+)\"")

    @Test
    fun everyTargetHasOnePageWithThreeToFiveStepsAndAllSevenProblemsExist() {
        val targets = HelpGuide.featurePages.map { it.target }
        assertEquals(HelpTarget.entries.toSet(), targets.toSet())
        assertEquals(HelpTarget.entries.size, targets.size)

        for (page in HelpGuide.featurePages) {
            assertTrue("${page.title} must have 3..5 steps (found ${page.steps.size})", page.steps.size in 3..5)
            assertTrue("${page.title} must explain what leaves the phone", page.leavesPhone.isNotBlank())
            assertTrue("${page.title} must explain what never leaves the phone", page.neverLeavesPhone.isNotBlank())
            assertTrue("${page.title} must reference at least one real button", page.buttons.isNotEmpty())
        }

        val requiredProblemIds = setOf(
            "bubble_not_showing",
            "restricted_settings",
            "keyboard_not_switching_back",
            "chatgpt_sign_in",
            "refused_gemini_key",
            "daily_limit",
            "late_reminders",
            "folding_closes_app",
        )
        assertEquals(requiredProblemIds, HelpGuide.troubleshooting.map { it.id }.toSet())
    }

    @Test
    fun everyButtonNamedInGuideExistsInThatModulesStringsXml() {
        val featureRoot = locateFeatureDirectory()
        val moduleStrings = HashMap<String, Set<String>>()

        fun stringsFor(module: String): Set<String> = moduleStrings.getOrPut(module) {
            loadAndroidStrings(File(featureRoot, "$module/src/main/res/values/strings.xml"))
        }

        // 1. Check every feature page: both declared HelpButtonRefs and every quoted button name in prose.
        for (page in HelpGuide.featurePages) {
            val declaredLabels = page.buttons.map { it.label }.toSet()
            val missing = verifyButtonRefs(page.buttons, ::stringsFor)
            assertTrue(
                "Missing button strings for ${page.title}: $missing",
                missing.isEmpty(),
            )
            val prose = (page.steps + page.leavesPhone + page.neverLeavesPhone).joinToString("\n")
            val quoted = quotedLabelRegex.findAll(prose).map { it.groupValues[1] }.toSet()
            val undeclared = quoted - declaredLabels
            assertTrue(
                "Quoted button label(s) in ${page.title} not declared in HelpButtonRef list: $undeclared",
                undeclared.isEmpty(),
            )
        }

        // What's new names buttons too.
        for (item in WhatsNew.items) {
            val missing = verifyButtonRefs(item.buttons, ::stringsFor)
            assertTrue("Missing button strings for “${item.title}”: $missing", missing.isEmpty())
            val quoted = quotedLabelRegex.findAll(item.text).map { it.groupValues[1] }.toSet()
            assertEquals("Quoted and declared in “${item.title}”", item.buttons.map { it.label }.toSet(), quoted)
        }

        // 2. Check every troubleshooting topic the same way.
        for (topic in HelpGuide.troubleshooting) {
            val declaredLabels = topic.buttons.map { it.label }.toSet()
            val missing = verifyButtonRefs(topic.buttons, ::stringsFor)
            assertTrue(
                "Missing button strings for troubleshooting '${topic.title}': $missing",
                missing.isEmpty(),
            )
            val prose = topic.steps.joinToString("\n")
            val quoted = quotedLabelRegex.findAll(prose).map { it.groupValues[1] }.toSet()
            val undeclared = quoted - declaredLabels
            assertTrue(
                "Quoted button label(s) in '${topic.title}' not declared in HelpButtonRef list: $undeclared",
                undeclared.isEmpty(),
            )
        }
    }

    @Test
    fun verifierFailsWhenButtonNameDoesNotExistInModuleStrings() {
        val featureRoot = locateFeatureDirectory()
        val replyStrings = loadAndroidStrings(File(featureRoot, "reply/src/main/res/values/strings.xml"))
        val missing = verifyButtonRefs(
            refs = listOf(HelpButtonRef("reply", "Nonexistent Imaginary Button")),
            loader = { replyStrings },
        )
        assertFalse("Verifier must report missing buttons", missing.isEmpty())
    }

    private fun verifyButtonRefs(
        refs: List<HelpButtonRef>,
        loader: (String) -> Set<String>,
    ): List<String> = refs.mapNotNull { ref ->
        val available = loader(ref.module)
        if (ref.label in available) null else "${ref.module}: \"${ref.label}\""
    }

    private fun locateFeatureDirectory(): File {
        val candidates = listOf(
            File(".."),
            File("android/feature"),
        )
        return candidates.firstOrNull { File(it, "reply/src/main/res/values/strings.xml").isFile }
            ?: error("Could not locate android/feature directory from ${File(".").absolutePath}")
    }

    private fun loadAndroidStrings(xmlFile: File): Set<String> {
        assertTrue("Expected strings.xml at ${xmlFile.path}", xmlFile.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        val nodes = doc.getElementsByTagName("string")
        val values = HashSet<String>(nodes.length)
        for (i in 0 until nodes.length) {
            val raw = nodes.item(i).textContent.trim()
            val unescaped = raw
                .replace("\\'", "'")
                .replace("\\\"", "\"")
                .replace("\\n", "\n")
            values += unescaped
        }
        return values
    }
}
