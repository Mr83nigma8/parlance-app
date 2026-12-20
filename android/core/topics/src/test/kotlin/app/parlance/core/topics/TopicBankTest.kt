package app.parlance.core.topics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [TopicBank] and [TopicSelector].
 * All synthetic test inputs are invented TEST DATA.
 */
class TopicBankTest {

    // -------------------------------------------------------------------------
    // 1. Bank integrity, coverage & content rules
    // -------------------------------------------------------------------------

    @Test
    fun bankHasAtLeast300Prompts() {
        assertTrue(
            "Expected at least 300 prompts, got ${TopicBank.allPrompts.size}",
            TopicBank.allPrompts.size >= 300,
        )
    }

    @Test
    fun bankCoversAtLeast20DistinctInterestTags() {
        assertTrue(
            "Expected at least 20 tags, got ${TopicBank.allTags.size}",
            TopicBank.allTags.size >= 20,
        )
    }

    @Test
    fun allPromptIdsAreUnique() {
        val ids = TopicBank.allPrompts.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun allPromptTextsAreUniqueCaseInsensitive() {
        val normalized = TopicBank.allPrompts.map { it.text.trim().lowercase() }
        assertEquals(normalized.size, normalized.toSet().size)
    }

    @Test
    fun everyPromptIsShortAndEndsWithQuestionMark() {
        for (prompt in TopicBank.allPrompts) {
            assertTrue("Prompt ${prompt.id} too short", prompt.text.length >= 15)
            assertTrue(
                "Prompt ${prompt.id} too long (${prompt.text.length}): ${prompt.text}",
                prompt.text.length <= 140,
            )
            assertTrue(
                "Prompt ${prompt.id} should be a question",
                prompt.text.endsWith("?"),
            )
        }
    }

    @Test
    fun everyStageIsWellRepresented() {
        for (stage in TopicStage.entries) {
            val count = TopicBank.byStage(stage).size
            assertTrue("Stage $stage should have >= 50 prompts, had $count", count >= 50)
        }
    }

    @Test
    fun everyToneIsWellRepresented() {
        for (tone in TopicTone.entries) {
            val count = TopicBank.allPrompts.count { it.tone == tone }
            assertTrue("Tone $tone should have >= 80 prompts, had $count", count >= 80)
        }
    }

    @Test
    fun everyTagCoversEveryStageAndEveryTone() {
        for (tag in TopicBank.allTags) {
            val prompts = TopicBank.byTag(tag)
            assertTrue("Tag $tag should have >= 12 prompts, had ${prompts.size}", prompts.size >= 12)
            for (stage in TopicStage.entries) {
                assertTrue(
                    "Tag $tag missing stage $stage",
                    prompts.any { it.stage == stage },
                )
            }
            for (tone in TopicTone.entries) {
                assertTrue(
                    "Tag $tag missing tone $tone",
                    prompts.any { it.tone == tone },
                )
            }
        }
    }

    @Test
    fun everyPrimaryTagCoversEveryStageAndToneCombination() {
        val primaryTags = TopicBank.allPrompts.map { it.primaryTag }.toSet()
        assertTrue(primaryTags.size >= 20)
        for (tag in primaryTags) {
            val tagPrompts = TopicBank.allPrompts.filter { it.primaryTag == tag }
            for (stage in TopicStage.entries) {
                for (tone in TopicTone.entries) {
                    assertTrue(
                        "Primary tag $tag missing ($stage, $tone)",
                        tagPrompts.any { it.stage == stage && it.tone == tone },
                    )
                }
            }
        }
    }

    @Test
    fun allFirstMessagePromptsAreMarkedSafeForFirstMessage() {
        val firstMessages = TopicBank.byStage(TopicStage.FIRST_MESSAGE)
        assertTrue(firstMessages.isNotEmpty())
        assertTrue(firstMessages.all { it.safeForFirstMessage })
    }

    @Test
    fun deeperAndDatePrepPromptsAreNotMarkedSafeForFirstMessage() {
        val deeper = TopicBank.byStage(TopicStage.DEEPER)
        val datePrep = TopicBank.byStage(TopicStage.DATE_PREP)
        assertTrue(deeper.none { it.safeForFirstMessage })
        assertTrue(datePrep.none { it.safeForFirstMessage })
    }

    @Test
    fun bankContainsNoBannedWordsOrManipulativePickupLanguage() {
        val bannedWordRegex = Regex(
            "\\b(?:sexy|hot|kiss|bed|bedroom|naked|nude|hookup|naughty|seductive|seduce|cuddle|" +
                "pickup|heaven|angel|ugly|stupid|dumb|basic|desperate|prove|obey|jealous|ghost|" +
                "manipulate|manipulation|guilt|pressure|force)\\b",
            RegexOption.IGNORE_CASE,
        )
        val bannedPhraseRegex = Regex(
            "(?:hurt when you fell|hook up|make out|turn you on|owe me|must reply|why haven't you|" +
                "did it hurt|angel from heaven|your place or mine)",
            RegexOption.IGNORE_CASE,
        )
        for (prompt in TopicBank.allPrompts) {
            assertFalse(
                "Prompt ${prompt.id} matched banned word: ${prompt.text}",
                bannedWordRegex.containsMatchIn(prompt.text),
            )
            assertFalse(
                "Prompt ${prompt.id} matched banned phrase: ${prompt.text}",
                bannedPhraseRegex.containsMatchIn(prompt.text),
            )
        }
    }

    @Test
    fun earlyStagePromptsNeverMentionBodyMoneyOrPastPartners() {
        val earlyStages = setOf(TopicStage.FIRST_MESSAGE, TopicStage.GETTING_TO_KNOW)
        val restrictedRegex = Regex(
            "\\b(?:body|weight|height|tall|short|skinny|curvy|muscles|abs|looks|attractive|" +
                "handsome|gorgeous|pretty|cute|physique|diet|" +
                "money|salary|income|rich|poor|broke|rent|mortgage|debt|expensive|cheap|pay|afford|budget|wealth|" +
                "ex|exes|breakup|divorce|heartbreak|cheated|cheating)\\b",
            RegexOption.IGNORE_CASE,
        )
        val restrictedPhraseRegex = Regex(
            "(?:net worth|credit score|split the bill|past partner|past relationship|previous relationship|" +
                "last relationship|dating history|broke up|ex-boyfriend|ex-girlfriend|ex-husband|ex-wife)",
            RegexOption.IGNORE_CASE,
        )
        val earlyPrompts = TopicBank.allPrompts.filter { it.stage in earlyStages || it.safeForFirstMessage }
        assertTrue(earlyPrompts.isNotEmpty())
        for (prompt in earlyPrompts) {
            assertFalse(
                "Early prompt ${prompt.id} matched restricted word: ${prompt.text}",
                restrictedRegex.containsMatchIn(prompt.text),
            )
            assertFalse(
                "Early prompt ${prompt.id} matched restricted phrase: ${prompt.text}",
                restrictedPhraseRegex.containsMatchIn(prompt.text),
            )
        }
    }

    @Test
    fun lookupHelpersByIdAndByTagWorkCaseInsensitively() {
        val first = TopicBank.allPrompts.first()
        assertEquals(first, TopicBank.byId(first.id))
        assertNull(TopicBank.byId("non-existent-test-id"))
        assertTrue(TopicBank.byTag("  FOOD  ").isNotEmpty())
        assertEquals(TopicBank.byTag("food"), TopicBank.byTag("FOOD"))
        assertTrue(TopicBank.byTag("   ").isEmpty())
    }

    // -------------------------------------------------------------------------
    // 2. Selection rules (shared tags, stage, tone, safe flag)
    // -------------------------------------------------------------------------

    @Test
    fun zeroCountReturnsEmptyList() {
        val result = TopicSelector.select(count = 0, sharedTags = setOf("food"), stage = TopicStage.FIRST_MESSAGE)
        assertTrue(result.isEmpty())
    }

    @Test
    fun emptyBankReturnsEmptyList() {
        val result = TopicSelector.select(
            request = TopicSelectionRequest(count = 5, stage = TopicStage.FIRST_MESSAGE),
            bank = emptyList(),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun selectsExactRequestedCountWhenEnoughPromptsExist() {
        val result = TopicSelector.select(
            count = 5,
            sharedTags = setOf("food", "music", "travel"),
            stage = TopicStage.FIRST_MESSAGE,
            tone = TopicTone.CURIOUS,
            seed = 7L,
        )
        assertEquals(5, result.size)
        assertEquals(5, result.map { it.id }.toSet().size)
    }

    @Test
    fun allSelectedPromptsRespectRequestedStage() {
        for (stage in TopicStage.entries) {
            val result = TopicSelector.select(
                count = 10,
                sharedTags = setOf("coffee", "books", "outdoors"),
                stage = stage,
                seed = 123L,
            )
            assertEquals(10, result.size)
            assertTrue(result.all { it.stage == stage })
        }
    }

    @Test
    fun firstMessageSelectionOnlyReturnsSafeForFirstMessagePrompts() {
        val result = TopicSelector.select(
            count = 15,
            sharedTags = setOf("food", "travel", "music"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 99L,
        )
        assertEquals(15, result.size)
        assertTrue(result.all { it.safeForFirstMessage })
    }

    @Test
    fun requireSafeForFirstMessageFiltersAcrossAllStagesWhenStageIsNull() {
        val result = TopicSelector.select(
            TopicSelectionRequest(
                count = 20,
                stage = null,
                requireSafeForFirstMessage = true,
                seed = 55L,
            ),
        )
        assertEquals(20, result.size)
        assertTrue(result.all { it.safeForFirstMessage })
    }

    @Test
    fun sharedTagsArePrioritizedOverUnrelatedTags() {
        val shared = setOf("food", "music", "travel")
        val result = TopicSelector.select(
            count = 3,
            sharedTags = shared,
            stage = TopicStage.GETTING_TO_KNOW,
            tone = TopicTone.CURIOUS,
            seed = 42L,
        )
        assertEquals(3, result.size)
        assertTrue(result.all { prompt -> prompt.tags.any { it in shared } })
        assertTrue(result.all { it.stage == TopicStage.GETTING_TO_KNOW })
        assertTrue(result.all { it.tone == TopicTone.CURIOUS })
    }

    @Test
    fun sharedTagsMatchingIsCaseInsensitiveAndTrimmed() {
        val clean = TopicSelector.select(
            count = 3,
            sharedTags = setOf("coffee", "books", "pets"),
            stage = TopicStage.FIRST_MESSAGE,
            tone = TopicTone.WARM,
            seed = 19L,
        )
        val messy = TopicSelector.select(
            count = 3,
            sharedTags = setOf("  COFFEE ", "Books", "  pets"),
            stage = TopicStage.FIRST_MESSAGE,
            tone = TopicTone.WARM,
            seed = 19L,
        )
        assertEquals(clean, messy)
    }

    @Test
    fun requestedToneIsMatchedWhenAvailable() {
        for (tone in TopicTone.entries) {
            val result = TopicSelector.select(
                count = 8,
                sharedTags = setOf("movies", "gaming", "comedy"),
                stage = TopicStage.GETTING_TO_KNOW,
                tone = tone,
                seed = 31L,
            )
            assertEquals(8, result.size)
            assertTrue(result.all { it.tone == tone })
        }
    }

    @Test
    fun fallsBackToOtherTagsSameStageAndToneWhenSharedTagsHaveFewMatches() {
        val result = TopicSelector.select(
            count = 6,
            sharedTags = setOf("boardgames"),
            stage = TopicStage.DATE_PREP,
            tone = TopicTone.WARM,
            seed = 8L,
        )
        assertEquals(6, result.size)
        assertTrue(result.all { it.stage == TopicStage.DATE_PREP })
        assertTrue(result.all { it.tone == TopicTone.WARM })
        assertTrue(result.any { "boardgames" in it.tags })
    }

    @Test
    fun fallsBackToOtherTonesInSameStageWhenRequestedToneIsExhausted() {
        val allDatePrepPlayfulIds = TopicBank.byStage(TopicStage.DATE_PREP)
            .filter { it.tone == TopicTone.PLAYFUL }
            .map { it.id }
            .toSet()
        val result = TopicSelector.select(
            count = 5,
            sharedTags = setOf("food", "coffee"),
            stage = TopicStage.DATE_PREP,
            tone = TopicTone.PLAYFUL,
            usedPromptIds = allDatePrepPlayfulIds,
            seed = 12L,
        )
        assertEquals(5, result.size)
        assertTrue(result.all { it.stage == TopicStage.DATE_PREP })
        assertTrue(result.none { it.id in allDatePrepPlayfulIds })
    }

    @Test
    fun unknownSharedTagFallsBackGracefullyToBankForStageAndTone() {
        val result = TopicSelector.select(
            count = 4,
            sharedTags = setOf("test-unknown-hobby"),
            stage = TopicStage.FIRST_MESSAGE,
            tone = TopicTone.PLAYFUL,
            seed = 4L,
        )
        assertEquals(4, result.size)
        assertTrue(result.all { it.stage == TopicStage.FIRST_MESSAGE && it.tone == TopicTone.PLAYFUL })
    }

    @Test
    fun emptySharedTagsStillSelectsVariedPromptsForStageAndTone() {
        val result = TopicSelector.select(
            count = 6,
            sharedTags = emptySet(),
            stage = TopicStage.DEEPER,
            tone = TopicTone.WARM,
            seed = 77L,
        )
        assertEquals(6, result.size)
        assertTrue(result.all { it.stage == TopicStage.DEEPER && it.tone == TopicTone.WARM })
    }

    @Test
    fun nullStageAndNullToneCanSelectAcrossWholeBank() {
        val result = TopicSelector.select(
            count = 12,
            sharedTags = setOf("food", "music", "travel", "books"),
            stage = null,
            tone = null,
            seed = 101L,
        )
        assertEquals(12, result.size)
        assertTrue(result.map { it.stage }.toSet().size >= 2)
    }

    // -------------------------------------------------------------------------
    // 3. Variety rules (no two from the same tag in a row)
    // -------------------------------------------------------------------------

    @Test
    fun noTwoConsecutivePromptsShareAnyTagWhenAlternativesExist() {
        val result = TopicSelector.select(
            count = 15,
            sharedTags = setOf("food", "music", "travel", "books", "coffee"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 2026L,
        )
        assertEquals(15, result.size)
        for (i in 1 until result.size) {
            val prevTags = result[i - 1].tags.toSet()
            val currTags = result[i].tags.toSet()
            assertTrue(
                "Adjacent prompts ${result[i - 1].id} and ${result[i].id} shared tag(s): ${prevTags intersect currTags}",
                (prevTags intersect currTags).isEmpty(),
            )
        }
    }

    @Test
    fun singleSharedTagInterleavesOtherTagsToAvoidBackToBackRepeats() {
        val result = TopicSelector.select(
            count = 6,
            sharedTags = setOf("food"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 44L,
        )
        assertEquals(6, result.size)
        assertTrue("Expected first prompt to carry 'food', got ${result[0].tags}", "food" in result[0].tags)
        for (i in 1 until result.size) {
            val prevTags = result[i - 1].tags.toSet()
            val currTags = result[i].tags.toSet()
            assertTrue(
                "Consecutive prompts should not share any tag: ${prevTags intersect currTags}",
                (prevTags intersect currTags).isEmpty(),
            )
        }
    }

    @Test
    fun varietyStillHoldsAcrossMultipleSeedsAndAllStages() {
        for (stage in TopicStage.entries) {
            for (seed in listOf(0L, 1L, 42L, 999L, -55L)) {
                val result = TopicSelector.select(
                    count = 10,
                    sharedTags = setOf("outdoors", "art", "photography"),
                    stage = stage,
                    seed = seed,
                )
                assertEquals(10, result.size)
                for (i in 1 until result.size) {
                    assertNotEquals(result[i - 1].primaryTag, result[i].primaryTag)
                }
            }
        }
    }

    @Test
    fun singleTagMiniBankFallsBackGracefullyWhenNoAlternativeTagExists() {
        val miniBank = listOf(
            TopicPrompt("test-a1", "TEST DATA Question one?", listOf("food"), TopicStage.FIRST_MESSAGE, TopicTone.CURIOUS, true),
            TopicPrompt("test-a2", "TEST DATA Question two?", listOf("food"), TopicStage.FIRST_MESSAGE, TopicTone.WARM, true),
            TopicPrompt("test-a3", "TEST DATA Question three?", listOf("food"), TopicStage.FIRST_MESSAGE, TopicTone.PLAYFUL, true),
        )
        val result = TopicSelector.select(
            count = 3,
            sharedTags = setOf("food"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 1L,
            bank = miniBank,
        )
        assertEquals(3, result.size)
        assertEquals(setOf("test-a1", "test-a2", "test-a3"), result.map { it.id }.toSet())
    }

    @Test
    fun primaryTagFallbackWorksWhenAllPromptsShareASecondaryTag() {
        val miniBank = listOf(
            TopicPrompt("test-b1", "TEST DATA Coffee spot?", listOf("coffee", "local"), TopicStage.FIRST_MESSAGE, TopicTone.CURIOUS, true),
            TopicPrompt("test-b2", "TEST DATA Bookshop spot?", listOf("books", "local"), TopicStage.FIRST_MESSAGE, TopicTone.CURIOUS, true),
            TopicPrompt("test-b3", "TEST DATA Bakery spot?", listOf("food", "local"), TopicStage.FIRST_MESSAGE, TopicTone.CURIOUS, true),
        )
        val result = TopicSelector.select(
            count = 3,
            sharedTags = setOf("local"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 5L,
            bank = miniBank,
        )
        assertEquals(3, result.size)
        for (i in 1 until result.size) {
            assertNotEquals(result[i - 1].primaryTag, result[i].primaryTag)
        }
    }

    // -------------------------------------------------------------------------
    // 4. No-repeat rules (usedPromptIds)
    // -------------------------------------------------------------------------

    @Test
    fun usedPromptIdsAreNeverReturned() {
        val firstBatch = TopicSelector.select(
            count = 5,
            sharedTags = setOf("food", "music", "travel"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 10L,
        )
        val used = firstBatch.map { it.id }.toSet()
        val secondBatch = TopicSelector.select(
            count = 5,
            sharedTags = setOf("food", "music", "travel"),
            stage = TopicStage.FIRST_MESSAGE,
            usedPromptIds = used,
            seed = 10L,
        )
        assertEquals(5, secondBatch.size)
        assertTrue(secondBatch.none { it.id in used })
    }

    @Test
    fun repeatedCallsAccumulatingUsedIdsExhaustStageWithoutDuplicates() {
        val seen = mutableSetOf<String>()
        val totalDatePrep = TopicBank.byStage(TopicStage.DATE_PREP).size
        while (true) {
            val batch = TopicSelector.select(
                count = 7,
                stage = TopicStage.DATE_PREP,
                usedPromptIds = seen,
                seed = 77L,
            )
            if (batch.isEmpty()) break
            for (prompt in batch) {
                assertTrue("Duplicate prompt ${prompt.id} returned!", seen.add(prompt.id))
            }
        }
        assertEquals(totalDatePrep, seen.size)
    }

    @Test
    fun allPromptsInStageUsedReturnsEmptyList() {
        val allFirstIds = TopicBank.byStage(TopicStage.FIRST_MESSAGE).map { it.id }.toSet()
        val result = TopicSelector.select(
            count = 5,
            stage = TopicStage.FIRST_MESSAGE,
            usedPromptIds = allFirstIds,
            seed = 3L,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun askingForMoreThanRemainingUnusedReturnsAllRemaining() {
        val allDatePrep = TopicBank.byStage(TopicStage.DATE_PREP)
        val used = allDatePrep.drop(3).map { it.id }.toSet()
        val result = TopicSelector.select(
            count = 10,
            stage = TopicStage.DATE_PREP,
            usedPromptIds = used,
            seed = 15L,
        )
        assertEquals(3, result.size)
        assertTrue(result.none { it.id in used })
    }

    // -------------------------------------------------------------------------
    // 5. Determinism, validation & privacy
    // -------------------------------------------------------------------------

    @Test
    fun sameSeedProducesIdenticalResultsEveryTime() {
        val run1 = TopicSelector.select(
            count = 8,
            sharedTags = setOf("food", "books", "outdoors"),
            stage = TopicStage.GETTING_TO_KNOW,
            tone = TopicTone.CURIOUS,
            seed = 20261220L,
        )
        val run2 = TopicSelector.select(
            count = 8,
            sharedTags = setOf("food", "books", "outdoors"),
            stage = TopicStage.GETTING_TO_KNOW,
            tone = TopicTone.CURIOUS,
            seed = 20261220L,
        )
        assertEquals(run1, run2)
    }

    @Test
    fun differentSeedsProduceDifferentOrderings() {
        val seed1 = TopicSelector.select(
            count = 8,
            sharedTags = setOf("food", "music", "travel", "coffee"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 1L,
        ).map { it.id }
        val seed2 = TopicSelector.select(
            count = 8,
            sharedTags = setOf("food", "music", "travel", "coffee"),
            stage = TopicStage.FIRST_MESSAGE,
            seed = 99999L,
        ).map { it.id }
        assertNotEquals(seed1, seed2)
    }

    @Test
    fun determinismHoldsRegardlessOfBankInputOrder() {
        val reversedBank = TopicBank.allPrompts.reversed()
        val normal = TopicSelector.select(
            count = 10,
            sharedTags = setOf("movies", "gaming", "tech"),
            stage = TopicStage.DEEPER,
            seed = 404L,
            bank = TopicBank.allPrompts,
        )
        val reversed = TopicSelector.select(
            count = 10,
            sharedTags = setOf("movies", "gaming", "tech"),
            stage = TopicStage.DEEPER,
            seed = 404L,
            bank = reversedBank,
        )
        assertEquals(normal, reversed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeCountThrows() {
        TopicSelectionRequest(count = -1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun firstMessagePromptCannotBeUnsafe() {
        TopicPrompt(
            id = "test-invalid-safe",
            text = "TEST DATA Invalid prompt?",
            tags = listOf("food"),
            stage = TopicStage.FIRST_MESSAGE,
            tone = TopicTone.WARM,
            safeForFirstMessage = false,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun promptWithEmptyTagsThrows() {
        TopicPrompt(
            id = "test-empty-tags",
            text = "TEST DATA Missing tags?",
            tags = emptyList(),
            stage = TopicStage.DEEPER,
            tone = TopicTone.CURIOUS,
            safeForFirstMessage = false,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun promptWithUppercaseTagThrows() {
        TopicPrompt(
            id = "test-upper-tag",
            text = "TEST DATA Uppercase tag?",
            tags = listOf("Food"),
            stage = TopicStage.DEEPER,
            tone = TopicTone.CURIOUS,
            safeForFirstMessage = false,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun promptWithDuplicateTagsThrows() {
        TopicPrompt(
            id = "test-dup-tags",
            text = "TEST DATA Duplicate tags?",
            tags = listOf("food", "food"),
            stage = TopicStage.DEEPER,
            tone = TopicTone.CURIOUS,
            safeForFirstMessage = false,
        )
    }

    @Test
    fun toStringOmitsPromptTextAndUserDetails() {
        val secret = "TEST DATA PRIVATE_NAME_OR_TEXT_99"
        val prompt = TopicPrompt(
            id = "test-privacy-1",
            text = "$secret?",
            tags = listOf("food"),
            stage = TopicStage.FIRST_MESSAGE,
            tone = TopicTone.WARM,
            safeForFirstMessage = true,
        )
        val request = TopicSelectionRequest(
            count = 3,
            sharedTags = setOf(secret),
            stage = TopicStage.FIRST_MESSAGE,
            tone = TopicTone.WARM,
            usedPromptIds = setOf(secret),
            seed = 7L,
        )
        assertNotNull(prompt.toString())
        assertFalse(prompt.toString().contains(secret))
        assertFalse(request.toString().contains(secret))
    }
}
