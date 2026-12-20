package app.parlance.feature.assist

import java.util.Locale

/**
 * Web browsers, and which website is open in one (issue #61), so a chat-area frame is remembered for
 * each website rather than for the whole browser. Only the site's domain is ever kept, such as
 * "example.com", never the full address: no page, no query, no account name.
 */
object BrowserSites {

    /**
     * Browsers by package, with the view IDs of their address bars. Chrome's is from Chromium's
     * source; the others are best known and are awaiting physical-device verification.
     */
    private val addressBars: Map<String, List<String>> = mapOf(
        "com.android.chrome" to listOf("url_bar"),
        "com.chrome.beta" to listOf("url_bar"),
        "com.chrome.dev" to listOf("url_bar"),
        "com.chrome.canary" to listOf("url_bar"),
        "com.sec.android.app.sbrowser" to listOf("location_bar_edit_text"),
        "com.sec.android.app.sbrowser.beta" to listOf("location_bar_edit_text"),
        "org.mozilla.firefox" to listOf("mozac_browser_toolbar_url_view"),
        "com.microsoft.emmx" to listOf("url_bar"),
        "com.brave.browser" to listOf("url_bar"),
        "com.opera.browser" to listOf("url_field"),
        "com.duckduckgo.mobile.android" to listOf("omnibarTextInput"),
        "com.vivaldi.browser" to listOf("url_bar"),
        "com.kiwibrowser.browser" to listOf("url_bar"),
    )

    // Letters, digits and hyphens, in two or more dot-separated parts.
    private val host = Regex("""[\p{L}\p{N}](?:[\p{L}\p{N}-]*[\p{L}\p{N}])?(?:\.[\p{L}\p{N}](?:[\p{L}\p{N}-]*[\p{L}\p{N}])?)+""")

    /** Prefixes that name the same site: www.example.com and m.example.com are example.com. */
    private val samePrefixes = listOf("www.", "m.", "mobile.")

    private const val MAX_HOST_LENGTH = 253

    /** The last website seen in each browser, in memory only, for when its address bar has scrolled away. */
    private val lastSites = HashMap<String, String>()

    fun isBrowser(app: String): Boolean = app in addressBars

    /** The full view IDs of [app]'s address bar, such as "com.android.chrome:id/url_bar". */
    fun addressBarIds(app: String): List<String> = addressBars[app].orEmpty().map { "$app:id/$it" }

    /**
     * The website's domain in what an address bar shows, such as "example.com" for
     * "https://www.example.com/messages/123?tab=2", or null when it isn't an address (search words,
     * a browser page such as chrome://newtab).
     */
    fun siteOf(address: String): String? {
        val text = address.trim().lowercase(Locale.ROOT)
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val afterScheme = if ("://" in text) text.substringAfter("://") else text
        var name = afterScheme.takeWhile { it != '/' && it != '?' && it != '#' }
        name = name.substringAfterLast('@').substringBefore(':').trimEnd('.')
        for (prefix in samePrefixes) {
            if (name.startsWith(prefix) && name.count { it == '.' } >= 2) name = name.removePrefix(prefix)
        }
        return name.takeIf { it.length <= MAX_HOST_LENGTH && host.matches(it) }
    }

    /** Remembers that [site] was just seen in [app], in memory only. */
    @Synchronized
    fun remember(app: String, site: String) {
        lastSites[app] = site
    }

    /** The website last seen in [app] since Parlance started, if any. */
    @Synchronized
    fun lastSite(app: String): String? = lastSites[app]

    /** Forgets every website seen, as when Parlance stops. For tests. */
    @Synchronized
    internal fun forget() {
        lastSites.clear()
    }
}
