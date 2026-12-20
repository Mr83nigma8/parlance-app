package app.parlance.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Usernames and where a chat came from (issue #61). Every name here is invented test data. */
class UsernamesTest {

    @Test
    fun usernamesAreToldApartFromWordsPeopleWrite() {
        val usernames = listOf("MOONL1GHT", "Velvet_Fox", "SamTheMan", "@night.owl", "cici.b", "jo-anne-77", "NightOwl_88")
        for (name in usernames) assertTrue(name, Usernames.looksLikeUsername(name))

        val words = listOf(
            "Hey", "haha", "LOL", "NEW", "Menu", "ok", "Okay.", "Free on Friday?", "10:42", "2026", "a1", "HELLO",
            "x".repeat(41) + "1", "Thanks!", "night owl",
        )
        for (word in words) assertFalse(word, Usernames.looksLikeUsername(word))
    }

    @Test
    fun usernamesMatchWithoutCapitalsOrAnAt() {
        assertTrue(Usernames.same("@Velvet_Fox", "velvet_fox "))
        assertFalse(Usernames.same("Velvet_Fox", "Velvet_Fax"))
        assertFalse(Usernames.same(null, "x"))
        assertFalse(Usernames.same("", ""))
        assertEquals("velvet_fox", Usernames.key(" @Velvet_Fox"))
    }

    @Test
    fun aNameWrittenBeforeAMessageIsFoundAndTakenOut() {
        assertEquals("VELVET7", Usernames.prefixName("VELVET7: hey there"))
        assertNull("Not distinctive enough", Usernames.prefixName("Note: bring snacks"))
        assertNull(Usernames.prefixName("10:42 PM"))
        assertNull(Usernames.prefixName("https://example.com is cool"))

        assertEquals("hey there", Usernames.withoutPrefix("velvet7:  hey there", "VELVET7"))
        assertNull(Usernames.withoutPrefix("VELVET7:", "VELVET7"))
        assertNull(Usernames.withoutPrefix("MOONL1GHT: hey", "VELVET7"))
    }

    @Test
    fun savedUsernamesAreCleanedAndKeptInOrder() {
        val cleaned = Usernames.clean(
            listOf(
                OwnUsername(" nightowl-social.example ", " NightOwl_88 "),
                OwnUsername("NIGHTOWL-SOCIAL.EXAMPLE", "@nightowl_88"),
                OwnUsername("", "Somebody_1"),
                OwnUsername("Some app", " "),
                OwnUsername("Some app", "x".repeat(Usernames.MAX_USERNAME_LENGTH + 1)),
                OwnUsername("Some app", "Moon_Fan"),
            ),
        )

        assertEquals(listOf(OwnUsername("nightowl-social.example", "NightOwl_88"), OwnUsername("Some app", "Moon_Fan")), cleaned)
        assertEquals(Usernames.MAX_SAVED, Usernames.clean(List(80) { OwnUsername("Site $it", "User_$it") }).size)
    }

    @Test
    fun usernamesAndPlacesNeverAppearInToString() {
        val described = listOf(
            OwnUsername("nightowl-social.example", "NightOwl_88").toString(),
            ChatSource("com.example.browser", "nightowl-social.example", "Example Browser").toString(),
        )
        for (text in described) {
            assertFalse(text, "NightOwl" in text || "nightowl" in text || "example" in text)
        }
    }

    @Test
    fun aUsernameBelongsToTheWebsiteOrElseTheApp() {
        assertEquals("nightowl-social.example", ChatSource("com.example.browser", "nightowl-social.example", "Example Browser").platform)
        assertEquals("Example Chat", ChatSource("com.example.chat", null, " Example Chat ").platform)
        assertEquals("com.example.chat", ChatSource("com.example.chat", null, " ").platform)
    }
}
