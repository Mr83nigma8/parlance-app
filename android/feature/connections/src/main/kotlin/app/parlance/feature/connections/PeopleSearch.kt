package app.parlance.feature.connections

import java.text.Normalizer
import java.util.Locale

/**
 * Search in the People list, by real name, confirmed nickname or linked username. Letter case, accents
 * and a leading @ don't matter, and phone numbers match by their digits. It only filters what's on
 * screen: it never decides who someone is.
 */
internal object PeopleSearch {

    private val MARKS = Regex("\\p{Mn}+")
    private const val PHONE_PUNCTUATION = " ().-+"
    private const val MIN_PHONE_DIGITS = 3

    fun matches(row: PersonRow, query: String): Boolean {
        val wanted = fold(query).removePrefix("@").trim()
        if (wanted.isEmpty()) return true
        val handles = row.links.map { it.handle }
        val texts = listOf(row.name) + row.nicknames + handles
        if (texts.any { fold(it).contains(wanted) }) return true
        val digits = wanted.filter { it in '0'..'9' }
        val looksLikePhone = digits.length >= MIN_PHONE_DIGITS && wanted.all { it in '0'..'9' || it in PHONE_PUNCTUATION }
        return looksLikePhone && handles.any { handle -> handle.filter { it in '0'..'9' }.contains(digits) }
    }

    /** [text] without accents, in lowercase: how names are compared. */
    fun fold(text: String): String =
        MARKS.replace(Normalizer.normalize(text.trim(), Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
}
