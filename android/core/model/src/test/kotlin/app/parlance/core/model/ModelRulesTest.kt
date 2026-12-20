package app.parlance.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRulesTest {

    @Test
    fun idsAreRandomCanonicalUuids() {
        val ids = List(100) { ConnectionId.random() }
        assertEquals(100, ids.toSet().size)
        ids.forEach { assertTrue(Regex("[0-9a-f-]{36}").matches(it.value)) }
        assertNotEquals(FactId.random().value, FactId.random().value)
    }

    @Test
    fun anIdIsNeverANameOrANonCanonicalUuid() {
        // TEST DATA: an invented name.
        assertThrows(IllegalArgumentException::class.java) { ConnectionId("Quillara Zentrevo") }
        assertThrows(IllegalArgumentException::class.java) { ConnectionId("") }
        val upper = ConnectionId.random().value.uppercase()
        assertThrows(IllegalArgumentException::class.java) { ConnectionId(upper) }
        assertThrows(IllegalArgumentException::class.java) { FactId("1-2-3-4-5") }
        assertThrows(IllegalArgumentException::class.java) { SessionId("not-a-uuid") }
        assertThrows(IllegalArgumentException::class.java) { ChannelLinkId(" ") }
    }

    @Test
    fun channelsAreLowercaseAppIds() {
        assertEquals("com.example.chatapp", Channel.forApp(" Com.Example.ChatApp ").key)
        assertEquals("sms", Channel.SMS.key)
        assertThrows(IllegalArgumentException::class.java) { Channel("Com.Example") }
        assertThrows(IllegalArgumentException::class.java) { Channel("") }
        assertThrows(IllegalArgumentException::class.java) { Channel("has space") }
    }

    @Test
    fun handlesCompareWithoutCaseSpacesOrALeadingAt() {
        // TEST DATA: invented handles.
        assertEquals("quillara.z", ChannelLink.keyOf("  @Quillara.Z "))
        assertEquals("quillara.z", ChannelLink.keyOf("quillara.z"))
        // Similar handles stay different: there is no fuzzy matching.
        assertNotEquals(ChannelLink.keyOf("@quillara.z"), ChannelLink.keyOf("@quillaria.z"))
        assertNotEquals(ChannelLink.keyOf("@quillara.z"), ChannelLink.keyOf("@quillara.z2"))
    }

    @Test
    fun phoneNumbersCompareByTheirDigits() {
        // TEST DATA: 555-01xx numbers are reserved for fiction.
        assertEquals("+15550100142", ChannelLink.keyOf("+1 (555) 010-0142"))
        assertEquals("+15550100142", ChannelLink.keyOf("+1.555.010.0142"))
        assertEquals("5550100142", ChannelLink.keyOf("555 010 0142"))
        assertNotEquals(ChannelLink.keyOf("555 010 0142"), ChannelLink.keyOf("555 010 0143"))
    }

    @Test
    fun emptyOrOverlongHandlesAreRefused() {
        assertThrows(IllegalArgumentException::class.java) { ChannelLink.keyOf("") }
        assertThrows(IllegalArgumentException::class.java) { ChannelLink.keyOf("   ") }
        assertThrows(IllegalArgumentException::class.java) { ChannelLink.keyOf("@") }
        assertThrows(IllegalArgumentException::class.java) {
            ChannelLink.keyOf("a".repeat(ChannelLink.MAX_HANDLE_LENGTH + 1))
        }
    }

    @Test
    fun aFactTheUserEnteredIsAlwaysConfirmed() {
        val now = Instant.parse("2026-12-17T12:00:00Z")
        assertThrows(IllegalArgumentException::class.java) {
            // TEST DATA: invented fact.
            Fact(FactId.random(), ConnectionId.random(), FactCategory.NOTE, "Invented", Provenance.USER_ENTERED, false, now, now)
        }
        val inferred = Fact(FactId.random(), ConnectionId.random(), FactCategory.NOTE, "Invented", Provenance.INFERRED, false, now, now)
        assertEquals(false, inferred.confirmed)
    }

    @Test
    fun storedKeysRoundTripAndUnknownKeysAreNull() {
        Provenance.entries.forEach { assertEquals(it, Provenance.fromKey(it.key)) }
        FactCategory.entries.forEach { assertEquals(it, FactCategory.fromKey(it.key)) }
        assertEquals(Provenance.entries.size, Provenance.entries.map { it.key }.toSet().size)
        assertEquals(FactCategory.entries.size, FactCategory.entries.map { it.key }.toSet().size)
        assertNull(Provenance.fromKey("confirmed"))
        assertNull(FactCategory.fromKey("NOTE"))
    }

    @Test
    fun storedCategoryKeysNeverChange() {
        // These keys are in the owner's vault: renaming one would hide his details under Other.
        assertEquals(
            listOf(
                "note", "nickname", "birthday", "favorite", "interest", "activity", "date_idea", "event",
                "preference", "goal", "other", "favorite_color", "favorite_food", "hobby",
            ),
            FactCategory.entries.map { it.key },
        )
    }
}
