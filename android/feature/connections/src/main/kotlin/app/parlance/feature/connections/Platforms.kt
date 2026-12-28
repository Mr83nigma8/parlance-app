package app.parlance.feature.connections

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.parlance.core.model.Channel
import app.parlance.core.model.ListedApps

/**
 * The apps a username can be linked in, and how apps are named on screen. The listed ones are
 * [ListedApps], which Reply ideas shares, so a username linked here is recognized there too. Anything
 * else (a website, or an app that isn't listed) is Other: its channel is made from the name the owner
 * types, such as "lanternly".
 */
object Platforms {

    /** Names that mean text messages when typed for Other. */
    private val textMessageNames = setOf("text messages", "text message", "texts", "text", "sms", "messages")

    private val NOT_KEY = Regex("[^a-z0-9]+")
    private const val MAX_KEY_LENGTH = 100

    /** What the platform choices offer, in order: text messages first. */
    val choices: List<Channel> = listOf(Channel.SMS) + ListedApps.channels

    /** The app's name, or null for text messages and for apps not in the list. */
    fun appName(channel: Channel): String? = ListedApps.nameOf(channel)

    /**
     * The channel for an app or site named [name], typed for Other: a listed app when the name is
     * one of theirs (so "whatsapp" is WhatsApp's own channel), text messages for "SMS" and the
     * like, or else a channel made from the name, such as "lanternly". Null when there's nothing
     * usable in it.
     */
    fun channelForName(name: String): Channel? {
        val folded = PeopleSearch.fold(name)
        if (folded.isEmpty()) return null
        ListedApps.named(folded)?.let { return it }
        if (folded in textMessageNames) return Channel.SMS
        val key = NOT_KEY.replace(folded, "-").take(MAX_KEY_LENGTH).trim('-')
        return if (key.isEmpty()) null else ListedApps.canonical(Channel(key))
    }

    /** How an Other channel is named on screen, such as "Lanternly". */
    fun otherName(channel: Channel): String = ListedApps.shortName(channel)
}

/** How [channel] is named on screen: the app's name, "Text messages", or the name typed for Other. */
@Composable
fun platformName(channel: Channel): String =
    if (channel == Channel.SMS) stringResource(R.string.people_platform_sms) else Platforms.appName(channel) ?: Platforms.otherName(channel)
