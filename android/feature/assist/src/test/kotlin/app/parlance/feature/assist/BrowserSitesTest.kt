package app.parlance.feature.assist

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which website a browser shows (issue #61): only the domain is ever kept. Every address here is invented. */
class BrowserSitesTest {

    @After
    fun forgetTheSitesSeen() {
        BrowserSites.forget()
    }

    @Test
    fun onlyTheWebsitesDomainIsKept() {
        assertEquals("nightowl-social.example", BrowserSites.siteOf("https://www.nightowl-social.example/messages/123?tab=2#latest"))
        assertEquals("nightowl-social.example", BrowserSites.siteOf("nightowl-social.example/inbox"))
        assertEquals("example.com", BrowserSites.siteOf("m.example.com"))
        assertEquals("chat.example.org", BrowserSites.siteOf("https://someone:secret@chat.example.org:8443/room"))
        assertEquals("example.co.uk", BrowserSites.siteOf("WWW.Example.CO.UK"))
        assertEquals("m.co", BrowserSites.siteOf("m.co"))
    }

    @Test
    fun searchWordsAndBrowserPagesAreNoWebsite() {
        for (text in listOf("", "  ", "dating tips", "chrome://newtab", "localhost", "about:blank", "-bad-.example", "a..b")) {
            assertNull(text, BrowserSites.siteOf(text))
        }
    }

    @Test
    fun browsersAreKnownByTheirPackagesAndAddressBars() {
        assertTrue(BrowserSites.isBrowser("com.android.chrome"))
        assertTrue(BrowserSites.isBrowser("com.sec.android.app.sbrowser"))
        assertFalse(BrowserSites.isBrowser("com.example.chat"))
        assertEquals(listOf("com.android.chrome:id/url_bar"), BrowserSites.addressBarIds("com.android.chrome"))
        assertEquals(emptyList<String>(), BrowserSites.addressBarIds("com.example.chat"))
    }

    @Test
    fun theLastWebsiteSeenStandsInWhenTheAddressBarHasScrolledAway() {
        assertNull(BrowserSites.lastSite("com.android.chrome"))

        BrowserSites.remember("com.android.chrome", "nightowl-social.example")

        assertEquals("nightowl-social.example", BrowserSites.lastSite("com.android.chrome"))
        assertNull(BrowserSites.lastSite("org.mozilla.firefox"))
    }
}
