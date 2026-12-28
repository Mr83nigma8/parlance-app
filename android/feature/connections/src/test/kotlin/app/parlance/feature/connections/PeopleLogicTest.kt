package app.parlance.feature.connections

import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.ListedApps
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search, the apps offered for linking, and the order of details. TEST DATA: invented names only. */
class PeopleLogicTest {

    private fun row(name: String, nicknames: List<String> = emptyList(), handles: List<String> = emptyList()): PersonRow {
        val id = ConnectionId.random()
        val links = handles.map { ChannelLink(ChannelLinkId.random(), id, TestPeople.HINGE, it, Instant.EPOCH) }
        return PersonRow(id, name, nicknames, links, Instant.EPOCH)
    }

    @Test
    fun searchIgnoresCaseAccentsAndSurroundingSpaces() {
        val zoe = row("Zoë Quarvel")

        assertTrue(PeopleSearch.matches(zoe, "zoe"))
        assertTrue(PeopleSearch.matches(zoe, "  QUARV "))
        assertTrue(PeopleSearch.matches(zoe, "zoë q"))
        assertTrue("An empty search shows everyone", PeopleSearch.matches(zoe, "   "))
        assertFalse(PeopleSearch.matches(zoe, "zoey"))
    }

    @Test
    fun searchFindsConfirmedNicknamesAndHandlesWithOrWithoutTheirAt() {
        val quillara = row(TestPeople.QUILLARA, nicknames = listOf(TestPeople.QUILLARA_NICKNAME), handles = listOf(TestPeople.QUILLARA_HANDLE))

        assertTrue(PeopleSearch.matches(quillara, "lumi"))
        assertTrue(PeopleSearch.matches(quillara, "@quillara.zen"))
        assertTrue(PeopleSearch.matches(quillara, "quillara.zen"))
        assertFalse(PeopleSearch.matches(quillara, "@quillaria"))
    }

    @Test
    fun searchFindsPhoneNumbersByTheirDigits() {
        val odran = row(TestPeople.ODRAN, handles = listOf(TestPeople.FICTIONAL_PHONE))

        assertTrue(PeopleSearch.matches(odran, "555-0100"))
        assertTrue(PeopleSearch.matches(odran, "(555) 010"))
        assertTrue(PeopleSearch.matches(odran, "0142"))
        assertFalse(PeopleSearch.matches(odran, "555-0143"))
        assertFalse("Two digits aren't a phone number", PeopleSearch.matches(row(TestPeople.QUILLARA), "42"))
    }

    @Test
    fun similarNamesDontMatchEachOther() {
        assertFalse(PeopleSearch.matches(row(TestPeople.QUILLARA), "Quillaria"))
        assertFalse(PeopleSearch.matches(row(TestPeople.QUILLARIA), "Quillara"))
        assertEquals(PeopleSearch.fold("Quillara Zentrevo"), PeopleSearch.fold(" QUILLARA ZENTREVO "))
    }

    @Test
    fun everyKindOfDetailHasOnePlaceOnThePage() {
        assertEquals(FactCategory.entries.toSet(), DetailCategories.ordered.toSet())
        assertEquals(FactCategory.entries.size, DetailCategories.ordered.size)
        assertEquals(FactCategory.NICKNAME, DetailCategories.ordered.first())
        assertEquals(setOf(FactCategory.BIRTHDAY), DetailCategories.single)
    }

    @Test
    fun linkingOffersTextMessagesFirstThenNamedApps() {
        val choices = Platforms.choices
        assertEquals(Channel.SMS, choices.first())
        assertEquals("SDC is the first app (owner request, 2026-12-27)", "SDC", Platforms.appName(choices[1]))
        assertEquals("No app is offered twice", choices.size, choices.toSet().size)
        choices.drop(1).forEach { assertNotNull("${it.key} has a name", Platforms.appName(it)) }
        assertEquals("Hinge", Platforms.appName(Channel("co.hinge.app")))
        assertEquals("WhatsApp", Platforms.appName(Channel.forApp("com.whatsapp")))
        assertNull(Platforms.appName(Channel.SMS))
        assertNull(Platforms.appName(Channel.forApp("com.example.unlisted")))
    }

    @Test
    fun otherPlatformsBecomeChannelsFromTheirNames() {
        assertEquals(Channel("lanternly"), Platforms.channelForName("  Lanternly "))
        assertEquals(Channel("moon-river-chat"), Platforms.channelForName("Moon River Chat!"))
        assertEquals(Channel("match-com"), Platforms.channelForName("Match.com"))
        // A listed app's name, or text messages, means that app's own channel.
        assertEquals(Channel("com.whatsapp"), Platforms.channelForName("whatsapp"))
        assertEquals(Channel("com.pof.android"), Platforms.channelForName("Plenty of Fish"))
        assertEquals(Channel.SMS, Platforms.channelForName("SMS"))
        for (typed in listOf("SDC", "sdc", " sdc.com ")) {
            assertEquals(typed, ListedApps.SDC, Platforms.channelForName(typed))
        }
        assertNull(Platforms.channelForName("   "))
        assertNull(Platforms.channelForName("!!!"))
    }

    @Test
    fun otherPlatformsAreNamedFromTheirChannels() {
        assertEquals("Lanternly", Platforms.otherName(Channel("lanternly")))
        assertEquals("Moon River Chat", Platforms.otherName(Channel("moon-river-chat")))
        assertEquals("Short names are shown in capitals", "ABC", Platforms.otherName(Channel("abc")))
        assertEquals("com.example.unlisted", Platforms.otherName(Channel("com.example.unlisted")))
    }
}
