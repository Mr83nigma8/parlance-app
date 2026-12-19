package app.parlance.feature.connections

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.parlance.core.model.Channel
import java.util.Locale

/**
 * The apps a username can be linked in, and how apps are named on screen. A listed app's channel
 * is its Android package name, the same one Parlance sees when it reads a chat from that app, so a
 * username linked here is recognized there too. Anything else (a website, or an app that isn't
 * listed) is Other: its channel is made from the name the owner types, such as "lanternly".
 */
internal object Platforms {

    /** Messaging, social and dating apps, by package name, as each app's Play Store address shows it. */
    private val apps: List<Pair<String, String>> = listOf(
        "com.whatsapp" to "WhatsApp",
        "com.instagram.android" to "Instagram",
        "com.facebook.orca" to "Messenger",
        "org.telegram.messenger" to "Telegram",
        "org.thoughtcrime.securesms" to "Signal",
        "com.snapchat.android" to "Snapchat",
        "com.discord" to "Discord",
        "co.hinge.app" to "Hinge",
        "com.tinder" to "Tinder",
        "com.bumble.app" to "Bumble",
        "com.okcupid.okcupid" to "OkCupid",
        "com.grindrapp.android" to "Grindr",
        "com.pof.android" to "Plenty of Fish",
        "com.badoo.mobile" to "Badoo",
        "com.ftw_and_co.happn" to "happn",
        "com.coffeemeetsbagel" to "Coffee Meets Bagel",
    )

    private val names: Map<String, String> = apps.toMap()

    /** Names that mean text messages when typed for Other. */
    private val textMessageNames = setOf("text messages", "text message", "texts", "text", "sms", "messages")

    private val NOT_KEY = Regex("[^a-z0-9]+")
    private const val MAX_KEY_LENGTH = 100
    private const val SHORT_NAME_LENGTH = 3

    /** What the platform choices offer, in order: text messages first. */
    val choices: List<Channel> = listOf(Channel.SMS) + apps.map { (packageName, _) -> Channel(packageName) }

    /** The app's name, or null for text messages and for apps not in the list. */
    fun appName(channel: Channel): String? = names[channel.key]

    /**
     * The channel for an app or site named [name], typed for Other: a listed app when the name is
     * one of theirs (so "whatsapp" is WhatsApp's own channel), text messages for "SMS" and the
     * like, or else a channel made from the name, such as "lanternly". Null when there's nothing
     * usable in it.
     */
    fun channelForName(name: String): Channel? {
        val folded = PeopleSearch.fold(name)
        if (folded.isEmpty()) return null
        apps.firstOrNull { (_, appName) -> PeopleSearch.fold(appName) == folded }?.let { (packageName, _) ->
            return Channel(packageName)
        }
        if (folded in textMessageNames) return Channel.SMS
        val key = NOT_KEY.replace(folded, "-").take(MAX_KEY_LENGTH).trim('-')
        return if (key.isEmpty()) null else Channel(key)
    }

    /**
     * How an Other channel is named on screen: short names in capitals ("abc" shows as "ABC"),
     * others with capital initials ("lanternly" shows as "Lanternly"). Package names show as they are.
     */
    fun otherName(channel: Channel): String {
        val key = channel.key
        if ('.' in key) return key
        if (key.length <= SHORT_NAME_LENGTH) return key.uppercase(Locale.ROOT)
        return key.split('-').filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }
}

/** How [channel] is named on screen: the app's name, "Text messages", or the name typed for Other. */
@Composable
internal fun platformName(channel: Channel): String =
    if (channel == Channel.SMS) stringResource(R.string.people_platform_sms) else Platforms.appName(channel) ?: Platforms.otherName(channel)
