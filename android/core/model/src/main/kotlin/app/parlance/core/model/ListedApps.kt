package app.parlance.core.model

import java.util.Locale

/**
 * The apps and sites offered by name wherever the owner says where he knows someone from. People and
 * Reply ideas share this list, so a username linked on one is recognized on the other.
 *
 * A listed app's channel is its Android package name, as its Play Store address shows it: the same one
 * Parlance sees when it reads a chat there. [SDC] is the exception. He uses it as a website and as an
 * app, so both, and usernames saved before SDC was on the list, count as one place.
 */
object ListedApps {

    /** SDC, one of the two places the owner uses most, with BLK (owner request, 2026-12-27). */
    val SDC: Channel = Channel("sdc")
    val BLK: Channel = Channel("com.affinityapps.blk")

    private val names: Map<Channel, String> = linkedMapOf(
        SDC to "SDC",
        BLK to "BLK",
        Channel("com.whatsapp") to "WhatsApp",
        Channel("com.instagram.android") to "Instagram",
        Channel("com.facebook.orca") to "Messenger",
        Channel("org.telegram.messenger") to "Telegram",
        Channel("org.thoughtcrime.securesms") to "Signal",
        Channel("com.snapchat.android") to "Snapchat",
        Channel("com.discord") to "Discord",
        Channel("co.hinge.app") to "Hinge",
        Channel("com.tinder") to "Tinder",
        Channel("com.bumble.app") to "Bumble",
        Channel("com.okcupid.okcupid") to "OkCupid",
        Channel("com.grindrapp.android") to "Grindr",
        Channel("com.pof.android") to "Plenty of Fish",
        Channel("com.badoo.mobile") to "Badoo",
        Channel("com.ftw_and_co.happn") to "happn",
        Channel("com.coffeemeetsbagel") to "Coffee Meets Bagel",
    )

    /** Other channels for a listed place: SDC's address as a website, and its Android app. */
    private val sameAs: Map<Channel, Channel> = mapOf(
        Channel("sdc-com") to SDC,
        Channel("com.sdcmedia.swingers.g4") to SDC,
    )

    /** Apps whose chats show a first name rather than a username, so a name there says little about who it is. */
    private val firstNames: Set<Channel> = setOf(
        BLK,
        Channel("co.hinge.app"),
        Channel("com.tinder"),
        Channel("com.bumble.app"),
        Channel("com.okcupid.okcupid"),
        Channel("com.badoo.mobile"),
        Channel("com.ftw_and_co.happn"),
        Channel("com.coffeemeetsbagel"),
    )

    fun showsFirstNames(channel: Channel): Boolean = canonical(channel) in firstNames

    /** What's offered, in order. */
    val channels: List<Channel> = names.keys.toList()

    /** The channel a place is saved under now, whichever way it was reached. */
    fun canonical(channel: Channel): Channel = sameAs[channel] ?: channel

    /** Every channel a username there may already be saved under, the one used now first. */
    fun everyChannelOf(channel: Channel): List<Channel> {
        val now = canonical(channel)
        return listOf(now) + sameAs.filterValues { it == now }.keys
    }

    /** The listed name, or null for text messages and anywhere that isn't listed. */
    fun nameOf(channel: Channel): String? = names[canonical(channel)]

    /**
     * How a place is named where there's no room to explain: its listed name, or one made from its key.
     * Short keys are shown in capitals ("abc" shows as "ABC"), others with capital initials ("lanternly"
     * shows as "Lanternly"), and package names as they are.
     */
    fun shortName(channel: Channel): String {
        nameOf(channel)?.let { return it }
        val key = channel.key
        if ('.' in key) return key
        if (key.length <= SHORT_NAME_LENGTH) return key.uppercase(Locale.ROOT)
        return key.split('-').filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }

    /** The detail that keeps where he knows someone from while there's no username to link. */
    fun knownFrom(channel: Channel): String = "Know them from ${shortName(channel)}"

    private const val SHORT_NAME_LENGTH = 3

    /** The listed app called [name], in lowercase, or null. */
    fun named(name: String): Channel? = names.entries.firstOrNull { it.value.lowercase(Locale.ROOT) == name }?.key
}
