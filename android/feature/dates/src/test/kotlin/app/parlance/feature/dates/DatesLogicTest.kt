package app.parlance.feature.dates

import app.parlance.core.dates.Interest
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import app.parlance.core.model.Provenance
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. All names and details here are invented. */
class DatesLogicTest {
    private val id = ConnectionId.random()

    private fun fact(text: String, category: FactCategory = FactCategory.HOBBY, confirmed: Boolean = true) =
        Fact(FactId.random(), id, category, text, Provenance.IMPORTED, confirmed, Instant.EPOCH, Instant.EPOCH)

    @Test
    fun keepsOnlyConfirmedPositiveInterestsAndTheirSource() {
        val tags = interestSources(fact("Live music, HIKING and reading / Music"))
        assertEquals(listOf(Interest.MUSIC, Interest.OUTDOORS, Interest.BOOKS), tags.map { it.tag })
        assertTrue(tags.all { it.category == FactCategory.HOBBY && it.provenance == Provenance.IMPORTED })
        assertEquals(Interest.FOOD, interestSources(fact("Pasta", FactCategory.FAVORITE_FOOD)).single().tag)
        for (ignored in listOf(
            fact("Music", confirmed = false), fact("Music", FactCategory.NOTE),
            fact("Hiking", FactCategory.DATE_IDEA), fact("Art", FactCategory.NICKNAME),
            fact("Cartography"), fact("Doesn't like sports and music"), fact("Dislikes dancing"),
        )) assertTrue(interestSources(ignored).isEmpty())
    }

    @Test
    fun personalItemsNeverDescribeThemselves() {
        val person = DatePerson(Connection(id, "Orla Testwell", Instant.EPOCH, Instant.EPOCH), null, null)
        assertEquals("DatePerson()", person.toString())
        assertEquals("InterestSource()", interestSources(fact("Live music")).single().toString())
        assertEquals("Marks()", Marks(mapOf("Museum visit" to Mark.SAVED)).toString())
        assertEquals("DatesRoute", DatesRoute.toString())
    }

    @Test
    fun noLogsNetworkTestVaultOrPersonalStatePersistenceInTheScreen() {
        val sources = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(sources.any { it.name == "DatesScreen.kt" })
        val disallowed = Regex("""\b(Log\.|Timber|println\(|printStackTrace|rememberSaveable|SavedStateHandle|unencryptedVaultForTests|okhttp3|java\.net|GeminiService|GeminiKey)""")
        sources.forEach { assertFalse(it.name, disallowed.containsMatchIn(it.readText())) }
        // Gemini is asked in one place, only from the button (owner request, 2026-12-24).
        assertEquals(listOf("DatesViewModel.kt"), sources.filter { "makeDateIdeas(" in it.readText() }.map { it.name })
    }
}
