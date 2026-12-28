package app.parlance.feature.keepintouch

import app.parlance.core.followups.FollowUpGroup
import app.parlance.core.followups.FollowUpReason
import java.time.ZonedDateTime
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA, identifiers only. */
class TrackerTest {
    private val noon = ZonedDateTime.parse("2026-12-24T12:00:00Z")

    @Test
    fun dailyBudgetSurvivesRestartsRemovalAndVaultDeletion() {
        val ids = (1..8).map { "test-" + it }.toSet()
        val full = ids.fold(Tracker()) { book, id -> book.change(id, Choice.THEM, noon) }.reconcile(ids, noon)
        assertEquals(5, full.shown.size)
        val restored = Json.decodeFromString(Tracker.serializer(), Json.encodeToString(Tracker.serializer(), full))
        val gone = restored.shown.take(2)
        val reduced = restored.change(gone[0], Choice.REMOVE, noon).reconcile(ids - gone[1], noon)
        assertEquals(3, reduced.shown.size)
        assertEquals(5, reduced.used)
        assertEquals(5, reduced.reconcile(ids, noon.plusDays(1)).shown.size)
        assertFalse(restored.toString().contains("test-"))
    }

    @Test
    fun twoUnansweredMessagesStayOutOfSuggestionsEvenAfterQuietOrResume() {
        val ids = setOf("test")
        val book = Tracker().change("test", Choice.THEM, noon).reconcile(ids, noon)
        val sent = book.change("test", Choice.ME, noon).change("test", Choice.ME, noon)
        val later = noon.plusDays(4)
        assertTrue(Overview(emptyList(), sent, noon).suggestions.isEmpty())
        val entry = sent.plan(later).entriesFor(FollowUpGroup.GONE_QUIET).single()
        assertEquals(FollowUpReason.GIVE_SPACE_AFTER_DOUBLE_TEXT, entry.reason)
        val paused = sent.change("test", Choice.SNOOZE, later)
        assertEquals(1, paused.plan(later).snoozedCount)
        val resumed = paused.change("test", Choice.DONE, later).change("test", Choice.RESUME, later)
        assertTrue(resumed.plan(later).suggestedFollowUps.isEmpty())
        val replied = resumed.change("test", Choice.THEM, later)
        assertEquals("test", replied.plan(later).suggestedFollowUps.single().personId)
    }

    @Test
    fun aChatSaysWhoseTurnItIsAndKeepsHowLongTheyveWaited() {
        val now = noon.toInstant()
        val theirs = Tracker().chatRead("test", 0, now)
        assertEquals(Turn(now.toEpochMilli(), 0), theirs.turns["test"])
        assertEquals("Read again with nothing new", theirs, theirs.chatRead("test", 0, now.plusSeconds(3600)))

        val answered = theirs.answered("test", now.plusSeconds(60))
        assertEquals(1, answered.turns.getValue("test").unanswered)
        assertEquals("A second idea isn't a second message", answered, answered.answered("test", now.plusSeconds(90)))
        assertEquals(3, answered.chatRead("test", 7, now.plusSeconds(120)).turns.getValue("test").unanswered)

        val done = theirs.change("test", Choice.DONE, noon)
        assertFalse("A new chat brings them back", done.chatRead("test", 0, now.plusSeconds(60)).turns.getValue("test").done)
    }
}
