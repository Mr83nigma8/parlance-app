package app.parlance.core.gateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The gateway's masking tests (backend/src/privacy/masking.test.ts), ported, plus the app's own cases. */
class MaskerTest {

    @Test
    fun replacesFullNamesAndEachPartOfThemAndRestoresThem() {
        val masker = Masker(listOf("Jordan Lee"))
        val text = "Jordan Lee said hi. Jordan is fun, and so is Lee."
        val masked = masker.mask(text)

        assertFalse(masked, Regex("Jordan|Lee").containsMatchIn(masked))
        assertEquals(text, masker.unmask(masked))
    }

    @Test
    fun matchesNamesInAnyCaseAndRestoresThemAsEntered() {
        val masker = Masker(listOf("Jordan"))
        val masked = masker.mask("JORDAN and jordan")

        assertEquals("[[PERSON_1]] and [[PERSON_1]]", masked)
        assertEquals("Jordan and Jordan", masker.unmask(masked))
    }

    @Test
    fun onlyMatchesWholeWords() {
        assertEquals("Annual plans with [[PERSON_1]]", Masker(listOf("Ann")).mask("Annual plans with Ann"))
    }

    @Test
    fun onlyMatchesEverydayWordNamesWithTheCapitalLettersGiven() {
        assertEquals("[[PERSON_1]] said he will come", Masker(listOf("Will")).mask("Will said he will come"))
    }

    @Test
    fun handlesAccentedNames() {
        assertEquals("[[PERSON_1]] and Zoe", Masker(listOf("Zoë")).mask("Zoë and Zoe"))
    }

    @Test
    fun masksHandlesEmailAddressesPhoneNumbersAndLinks() {
        val masker = Masker(emptyList())
        val text = "DM @jordan_lee or email jordan@example.com, call (555) 201-4433, see https://example.com/jordan"
        val masked = masker.mask(text)

        for (placeholder in listOf("[[HANDLE_1]]", "[[EMAIL_1]]", "[[PHONE_1]]", "[[LINK_1]]")) {
            assertTrue("$placeholder in $masked", placeholder in masked)
        }
        for (secret in listOf("@jordan_lee", "jordan@example.com", "201-4433", "https://")) {
            assertFalse("$secret in $masked", secret in masked)
        }
        assertEquals(text, masker.unmask(masked))
    }

    @Test
    fun leavesDatesTimesAndShortNumbersAlone() {
        val text = "Meet 2026-12-05 at 7:30, table 12"
        assertEquals(text, Masker(emptyList()).mask(text))
    }

    @Test
    fun givesTheSameValueTheSamePlaceholderAcrossMessages() {
        val masker = Masker(listOf("Sam"))
        assertEquals("[[PERSON_1]]", masker.mask("Sam"))
        assertEquals("[[PERSON_1]]!", masker.mask("sam!"))
    }

    @Test
    fun neutralizesTextThatImitatesAPlaceholder() {
        val masker = Masker(emptyList())
        val masked = masker.mask("[[PERSON_1]] is my nickname")

        assertFalse(masked, "[[PERSON_1]]" in masked)
        assertEquals("[[PERSON_1]]", masker.unmask("[[PERSON_1]]"))
    }

    @Test
    fun restoresPlaceholdersWrittenWithOtherSpacingOrCase() {
        val masker = Masker(listOf("Jordan"))
        masker.mask("Jordan")
        assertEquals("Hi Jordan!", masker.unmask("Hi [[ person_1 ]]!"))
    }

    @Test
    fun spotsPlaceholdersThatAreStillInTheText() {
        val masker = Masker(emptyList())
        assertTrue(masker.hasUnresolvedPlaceholder("Hi [[PERSON_7]]"))
        assertFalse(masker.hasUnresolvedPlaceholder("Hi there"))
    }

    // The app's own cases.

    @Test
    fun aHandleEnteredWithItsAtSignIsMaskedAsAName() {
        val masker = Masker(listOf("@jordan.lee"))
        assertEquals("Hi [[PERSON_1]]", masker.mask("Hi jordan.lee"))
    }

    @Test
    fun differentValuesGetDifferentNumbersAndEachKindCountsOnItsOwn() {
        val masker = Masker(listOf("Sam", "Jordan"))
        val masked = masker.mask("Sam, Jordan: a@example.com or b@example.com")

        assertEquals("[[PERSON_2]], [[PERSON_1]]: [[EMAIL_1]] or [[EMAIL_2]]", masked)
        assertEquals("Sam, Jordan: a@example.com or b@example.com", masker.unmask(masked))
    }

    @Test
    fun phoneNumbersWithACountryCodeAreMasked() {
        val masker = Masker(emptyList())
        val masked = masker.mask("Text me on +44 7700 900123 tonight")

        assertEquals("Text me on [[PHONE_1]] tonight", masked)
        assertEquals("Text me on +44 7700 900123 tonight", masker.unmask(masked))
    }

    @Test
    fun aPlaceholderTheModelMadeUpStaysAndIsSpotted() {
        val masker = Masker(listOf("Sam"))
        masker.mask("Sam")
        val answer = masker.unmask("Hi [[PERSON_1]] and [[PERSON_2]]")

        assertEquals("Hi Sam and [[PERSON_2]]", answer)
        assertTrue(masker.hasUnresolvedPlaceholder(answer))
    }

    @Test
    fun namesShorterThanTwoCharactersAreIgnored() {
        assertEquals("J and a cat", Masker(listOf("J")).mask("J and a cat"))
    }

    @Test
    fun toStringShowsNothingItHolds() {
        val masker = Masker(listOf("Jordan"))
        masker.mask("Jordan at jordan@example.com")
        assertFalse("ordan" in masker.toString())
        assertFalse("example" in masker.toString())
    }

    @Test
    fun theOwnersUsernamesBecomeOwnerPlaceholdersEvenAfterAnAt() {
        // Invented usernames (issue #61).
        val masker = Masker(listOf("MOONL1GHT"), ownNames = listOf("NightOwl_88"))

        val masked = masker.mask("@NightOwl_88 meet MOONL1GHT, nightowl_88")

        assertEquals("@[[OWNER_1]] meet [[PERSON_1]], [[OWNER_1]]", masked)
        assertEquals("@NightOwl_88 meet MOONL1GHT, NightOwl_88", masker.unmask(masked))
        assertTrue(masker.hasUnresolvedPlaceholder("[[OWNER_2]]"))
    }
}
