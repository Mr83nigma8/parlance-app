package app.parlance.feature.reply

import app.parlance.core.common.ChatSource
import app.parlance.core.model.Channel
import app.parlance.core.model.ListedApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SDC, the owner's main site (owner request, 2026-12-27), is one place on the website and in its app. */
class ReplyPlatformsTest {

    @Test
    fun sdcIsTheFirstAppOffered() {
        assertEquals(listOf(Channel.SMS, ListedApps.SDC), ReplyPlatforms.choices.take(2))
        assertEquals("SDC", ReplyPlatforms.appName(ListedApps.SDC))
    }

    @Test
    fun aChatReadThereSuggestsIt() {
        val website = ChatSource("com.android.chrome", site = "sdc.com", appName = "Chrome")
        val app = ChatSource("com.sdcmedia.swingers.g4", appName = "SDC Lifestyle")
        for (source in listOf(website, app)) {
            assertEquals(ListedApps.SDC, ReplyPlatforms.defaultChoiceFor(source).resolved)
            val looksIn = ReplyPlatforms.candidateChannels(source)
            assertTrue("Usernames saved before SDC was listed are found too", looksIn.containsAll(ListedApps.everyChannelOf(ListedApps.SDC)))
        }
        assertEquals("Elsewhere", ReplyPlatforms.choiceFor("Elsewhere").otherName)
    }
}
