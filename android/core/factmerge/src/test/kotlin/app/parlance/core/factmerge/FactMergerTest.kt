package app.parlance.core.factmerge

import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. All values, source indices, labels and handles are invented. */
class FactMergerTest {
    private val merger = FactMerger()
    private fun candidate(value: String, kind: String = "hobby", source: Int = 0) =
        FactCandidate(kind, value, source)

    private fun merge(vararg inputs: FactCandidate) = merger.merge(inputs.toList()).also {
        assertEquals(inputs.size, it.omitted + it.suggestions.size + it.conflicts.size)
    }

    private fun compare(kind: String, before: String, after: String, confirmed: Boolean = true) =
        merger.merge(listOf(candidate(after, kind)), listOf(ExistingFact("test-id", kind, before, confirmed)))

    @Test fun canonicalKeysRoundTrip() {
        assertEquals(14, DetailKind.entries.size)
        for (kind in DetailKind.entries) assertEquals(kind, DetailKind.fromKey(kind.key))
    }

    @Test fun foodMapsToFavoriteFood() {
        assertEquals(DetailKind.FAVORITE_FOOD, DetailKind.fromKey("food"))
    }

    @Test fun hobbiesMapsToHobby() {
        assertEquals(DetailKind.HOBBY, DetailKind.fromKey(" HOBBIES "))
    }

    @Test fun likesMapsToInterest() {
        assertEquals(DetailKind.INTEREST, DetailKind.fromKey("likes"))
    }

    @Test fun bioMapsToNote() {
        assertEquals(DetailKind.NOTE, DetailKind.fromKey("Bio"))
    }

    @Test fun dateIdeasAcceptSpacingAndCase() {
        for (key in listOf("Date Ideas", "date-idea", "dateIdea")) {
            assertEquals(DetailKind.DATE_IDEA, DetailKind.fromKey(key))
        }
    }

    @Test fun colorSynonymsMapToSameKind() {
        for (key in listOf("Favourite Colour", "favoriteColour", "color")) {
            assertEquals(DetailKind.FAVORITE_COLOR, DetailKind.fromKey(key))
        }
    }

    @Test fun unknownCategoryBecomesOther() {
        assertEquals(DetailKind.OTHER, DetailKind.fromKey("unlisted"))
    }

    @Test fun birthdaySynonymRecognized() {
        assertEquals(DetailKind.BIRTHDAY, DetailKind.fromKey("date_of_birth"))
    }

    private fun blocked(vararg labels: String) {
        val inputs = labels.flatMap { label ->
            listOf(candidate("test-value", label), candidate("test-value").copy(label = label))
        }
        val result = merger.merge(inputs)
        assertEquals(inputs.size, result.blockedSensitive)
        assertEquals(inputs.size, result.omitted)
        assertTrue(result.suggestions.isEmpty())
        assertTrue(result.conflicts.isEmpty())
        assertFalse(result.toString().contains("test-value"))
    }

    @Test fun blocksRaceAndEthnicity() = blocked("Race", "ethnic background", "ethnicity", "racial identity")
    @Test fun blocksReligion() = blocked("religion", "religious belief", "faith", "denomination")
    @Test fun blocksPolitics() = blocked("political affiliation", "party_registration", "politics", "voting record")
    @Test fun blocksHealthDetails() = blocked("health conditions", "medicalHistory", "diagnosis", "disability")
    @Test fun blocksOrientation() = blocked("sexual_orientation", "sexuality", "sexualOrientation")
    @Test fun blocksFinances() = blocked("income", "salaryRange", "finances", "bank account", "net worth")
    @Test fun blocksOfficialIds() = blocked("government ID", "passport number", "SSN", "driver’s license", "tax ID")
    @Test fun handlesDecoratedKeys() = blocked("ＲＡＣＥ", "r.e.l.i.g.i.o.n", "s.s.n.", "med\u200Bical")
    @Test fun guardRunsBeforeEmptyAndTruncationCounters() {
        val result = merge(candidate("", "income"), candidate("x".repeat(301), "medical"))
        assertEquals(2, result.blockedSensitive)
        assertEquals(0, result.empty)
        assertEquals(0, result.truncated)
    }

    @Test fun unrelatedSubstringsAreAllowed() {
        val result = merge(candidate("pottery").copy(label = "bracelets"), candidate("hiking").copy(label = "goals"))
        assertEquals(2, result.suggestions.size)
    }

    @Test fun dropsEmptyItems() {
        assertEquals(4, merge(candidate(""), candidate("   "), candidate("—  • "), candidate("...")).empty)
    }

    @Test fun stripsBulletsDashesQuotesAndExtraWhitespace() {
        val item = merge(candidate(" \n •\t—  “Painting \n small\u00a0  bowls”  ")).suggestions.single()
        assertEquals("Painting small bowls", item.value)
    }

    @Test fun keepsInternalPunctuation() {
        assertEquals("Rock ’n’ roll!", merge(candidate("Rock ’n’ roll!")).suggestions.single().value)
    }

    @Test fun capsValuesAndCountsTruncation() {
        val result = merge(candidate("a".repeat(301)))
        assertEquals(300, result.suggestions.single().value.length)
        assertEquals(1, result.truncated)
        assertEquals(0, result.omitted)
    }

    @Test fun capKeepsSurrogatePairsWhole() {
        val result = merge(candidate("x".repeat(299) + "🚀"))
        assertEquals("x".repeat(299), result.suggestions.single().value)
    }

    @Test fun exactLimitIsRetained() {
        val result = merge(candidate("x".repeat(300)))
        assertEquals(300, result.suggestions.single().value.length)
        assertEquals(0, result.truncated)
    }

    @Test fun mergesSynonymsAcrossFramesWithSortedUniqueSources() {
        val result = merge(candidate("Board games", "hobbies", 4), candidate("BOARD-GAMES!", "hobby", 1),
            candidate("boardgames", "hobby", 4))
        assertEquals(listOf(1, 4), result.suggestions.single().sourceIndices)
        assertEquals(2, result.duplicates)
    }

    @Test fun equivalentUnicodeComposes() {
        assertEquals(1, merge(candidate("Café"), candidate("Cafe\u0301")).duplicates)
    }

    @Test fun mergesSimplePlurals() {
        assertEquals(1, merge(candidate("book"), candidate("books")).duplicates)
    }

    @Test fun mergesIesPlurals() {
        assertEquals(1, merge(candidate("berries"), candidate("berry")).duplicates)
    }

    @Test fun mergesEsPlurals() {
        assertEquals(1, merge(candidate("watches"), candidate("watch")).duplicates)
    }

    @Test fun differentKindsAreIndependent() {
        assertEquals(2, merge(candidate("Blue", "color"), candidate("Blue", "nickname")).suggestions.size)
    }

    @Test fun choosesUncutWordingInEitherOrder() {
        val a = candidate("Mountain bik…", source = 8)
        val b = candidate("Mountain biking", source = 2)
        for (pair in listOf(listOf(a, b), listOf(b, a))) {
            val item = merger.merge(pair).suggestions.single()
            assertEquals("Mountain biking", item.value)
            assertEquals(listOf(2, 8), item.sourceIndices)
        }
    }

    @Test fun explicitCutOffCanBeShorter() {
        val result = merge(candidate("Wood").copy(cutOff = true), candidate("Wood carving"))
        assertEquals("Wood carving", result.suggestions.single().value)
    }

    @Test fun longMissingWordEndingMerges() {
        assertEquals("Photography", merge(candidate("Photogra"), candidate("Photography")).suggestions.single().value)
    }

    @Test fun differentCompletePhrasesStayDistinct() {
        assertEquals(2, merge(candidate("Reading"), candidate("Reading maps")).suggestions.size)
    }

    @Test fun commonFragmentDoesNotBridgeDifferentFacts() {
        val result = merge(candidate("Mountain…"), candidate("Mountain hiking"), candidate("Mountain biking"))
        assertEquals(3, result.suggestions.size)
    }

    @Test fun noPluralGuessForNickname() {
        assertEquals(2, merge(candidate("Oris", "nickname"), candidate("Ori", "nickname")).suggestions.size)
    }

    @Test fun confirmedExistingIsSuppressed() {
        val result = compare("hobby", "Board games", "board-game")
        assertEquals(1, result.alreadyKnown)
        assertTrue(result.suggestions.isEmpty())
    }

    @Test fun unconfirmedMatchIsAlsoKnown() {
        assertEquals(1, compare("interest", "Sailing", "SAILING", false).alreadyKnown)
    }

    @Test fun countsEachKnownGroupOnlyOnce() {
        val result = merger.merge(listOf(candidate("bird"), candidate("birds")),
            listOf(ExistingFact("test-1", "hobbies", "Birds", true)))
        assertEquals(1, result.duplicates)
        assertEquals(1, result.alreadyKnown)
        assertEquals(2, result.omitted)
    }

    @Test fun existingColorUsesSynonym() {
        val result = merger.merge(listOf(candidate("Blue", "color")),
            listOf(ExistingFact("test-2", "favorite_color", "blue", true)))
        assertTrue(result.conflicts.isEmpty())
        assertEquals(1, result.alreadyKnown)
    }

    @Test fun confirmedBirthdayDisagreementReturnsIdAndValue() {
        val item = compare("birthday", "May 1", "May 11").conflicts.single()
        assertEquals(FactStatus.CONFLICTS_WITH_EXISTING, item.status)
        assertEquals(listOf("test-id"), item.conflictingIds)
        assertEquals("May 11", item.value)
    }

    @Test fun dateSeparatorsDoNotChangeTheDate() {
        assertEquals(1, compare("birthday", "01/12", "01-12").alreadyKnown)
    }

    @Test fun dateBoundariesAreNeverConcatenated() {
        assertEquals(1, compare("birthday", "1/12", "11/2").conflicts.size)
    }

    @Test fun unconfirmedBirthdayDoesNotForceConflict() {
        assertEquals(FactStatus.NEW, compare("birthday", "July 3", "July 4", false).suggestions.single().status)
    }

    @Test fun colorConflictsListOnlyConfirmedIdsInStableOrder() {
        val result = merger.merge(listOf(candidate("Orange", "favorite_color")), listOf(
            ExistingFact("test-b", "color", "Blue", true),
            ExistingFact("test-a", "color", "Red", true),
            ExistingFact("test-c", "color", "Green", false),
        ))
        assertEquals(listOf("test-a", "test-b"), result.conflicts.single().conflictingIds)
    }

    @Test fun multipleFoodsCanCoexist() {
        val item = compare("favorite_food", "Soup", "Bread").suggestions.single()
        assertEquals(FactStatus.NEW, item.status)
        assertTrue(item.conflictingIds.isEmpty())
    }

    @Test fun defaultCapIsTwentyFive() {
        val result = merger.merge(List(30) { candidate("Test $it") })
        assertEquals(25, result.suggestions.size)
        assertEquals(5, result.overLimit)
    }

    @Test fun customCapPreservesFirstOccurrenceEvenWhenLaterWordingWins() {
        val result = FactMerger(1).merge(listOf(candidate("Paint…"), candidate("Gardening"), candidate("Painting")))
        assertEquals("Painting", result.suggestions.single().value)
        assertEquals(1, result.overLimit)
    }

    @Test fun zeroCapDoesNotHideConflict() {
        val result = FactMerger(0).merge(listOf(candidate("Pink", "color"), candidate("Design")),
            listOf(ExistingFact("test", "color", "Red", true)))
        assertEquals(1, result.conflicts.size)
        assertEquals(1, result.overLimit)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeLimit() { FactMerger(-1) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeSource() { candidate("Test", source = -1) }

    @Test fun emptyInputIsEmpty() {
        val result = merger.merge(emptyList())
        assertEquals(0, result.omitted)
        assertTrue(result.suggestions.isEmpty())
        assertTrue(result.conflicts.isEmpty())
    }

    @Test fun repeatedCallsAreDeterministic() {
        val inputs = listOf(candidate("Kayak"), candidate("Kayaks"), candidate("Tea", "food"))
        assertEquals(merger.merge(inputs), merger.merge(inputs))
    }

    @Test fun descriptionsOmitTextLabelsAndIds() {
        val incoming = candidate("test-private", "color").copy(label = "test-label")
        val old = ExistingFact("test-id", "color", "test-existing", true)
        val result = merger.merge(listOf(incoming), listOf(old))
        for (obj in listOf(incoming, old, result, result.conflicts.single(), candidate("test", "test-kind"))) {
            assertFalse(obj.toString().contains("test-"))
        }
    }
}
