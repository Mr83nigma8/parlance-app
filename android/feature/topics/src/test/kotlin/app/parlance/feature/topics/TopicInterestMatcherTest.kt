package app.parlance.feature.topics

import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import app.parlance.core.model.Provenance
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [TopicInterestMatcher] verifying confirmed-only interest/hobby/activity matching. TEST DATA. */
class TopicInterestMatcherTest {

    private fun fact(
        category: FactCategory,
        text: String,
        confirmed: Boolean = true,
        provenance: Provenance = Provenance.USER_ENTERED,
    ) = Fact(
        id = FactId("00000000-0000-0000-0000-000000000001"),
        connectionId = ConnectionId("00000000-0000-0000-0000-000000000002"),
        category = category,
        text = text,
        provenance = provenance,
        confirmed = confirmed,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )

    @Test
    fun matchesConfirmedInterestHobbyAndActivityOnly() {
        val hobby = TopicInterestMatcher.matchFact(fact(FactCategory.HOBBY, "Hiking and espresso"))
        assertEquals(setOf("outdoors", "coffee"), hobby.map { it.tag }.toSet())

        val activity = TopicInterestMatcher.matchFact(fact(FactCategory.ACTIVITY, "Enjoys board games, concerts"))
        assertEquals(setOf("boardgames", "music"), activity.map { it.tag }.toSet())

        // Unconfirmed facts are never matched
        assertTrue(
            TopicInterestMatcher.matchFact(
                fact(FactCategory.INTEREST, "Hiking", confirmed = false, provenance = Provenance.INFERRED),
            ).isEmpty(),
        )

        // Non-interest categories (notes, jobs, favorite food, etc.) are never matched
        assertTrue(TopicInterestMatcher.matchFact(fact(FactCategory.NOTE, "Hiking and coffee")).isEmpty())
        assertTrue(TopicInterestMatcher.matchFact(fact(FactCategory.FAVORITE_FOOD, "Sushi")).isEmpty())

        // Negative phrasing is rejected
        assertTrue(TopicInterestMatcher.matchFact(fact(FactCategory.INTEREST, "Dislikes hiking and coffee")).isEmpty())
        assertTrue(TopicInterestMatcher.matchFact(fact(FactCategory.HOBBY, "Not into gaming")).isEmpty())
    }
}
