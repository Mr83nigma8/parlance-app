package app.parlance.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ListedAppsTest {

    @Test
    fun sdcAndBlkComeFirstAndEveryListedAppHasItsOwnName() {
        assertEquals(listOf(ListedApps.SDC, ListedApps.BLK), ListedApps.channels.take(2))
        assertEquals("BLK", ListedApps.nameOf(Channel("com.affinityapps.blk")))
        assertEquals(ListedApps.BLK, ListedApps.named("blk"))
        ListedApps.channels.forEach { assertNotNull("${it.key} has a name", ListedApps.nameOf(it)) }
        val names = ListedApps.channels.map { ListedApps.nameOf(it) }
        assertEquals("No name twice", names.size, names.toSet().size)
    }

    @Test
    fun sdcIsOnePlaceAsAWebsiteAnAppOrATypedName() {
        val reachedBy = listOf("sdc", "sdc-com", "com.sdcmedia.swingers.g4").map(::Channel)
        for (channel in reachedBy) {
            assertEquals("SDC", ListedApps.nameOf(channel))
            assertEquals(ListedApps.SDC, ListedApps.canonical(channel))
            assertEquals("Usernames saved any of these ways are found", reachedBy.toSet(), ListedApps.everyChannelOf(channel).toSet())
            assertEquals("The one saved now is tried first", ListedApps.SDC, ListedApps.everyChannelOf(channel).first())
        }
    }

    @Test
    fun anywhereElseStaysAsItIs() {
        val hinge = Channel("co.hinge.app")
        assertEquals(listOf(hinge), ListedApps.everyChannelOf(hinge))
        assertEquals(hinge, ListedApps.named("hinge"))
        assertNull(ListedApps.named("lanternly"))
        assertNull(ListedApps.nameOf(Channel.SMS))
        assertEquals(Channel("lanternly"), ListedApps.canonical(Channel("lanternly")))
    }
}
