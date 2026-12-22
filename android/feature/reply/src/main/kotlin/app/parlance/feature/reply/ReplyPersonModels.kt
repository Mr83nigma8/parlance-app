package app.parlance.feature.reply

import app.parlance.core.common.ChatSource
import app.parlance.core.gateway.ProfileFact
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.vault.LinkProposal
import java.text.Normalizer
import java.time.Instant
import java.util.Locale

/**
 * The person currently chosen on the reply screen, loaded exclusively via `withConnection(id)`.
 * Only confirmed facts from `facts.forAssistance()` are ever stored here. [toString] shows only IDs and counts.
 */
data class ReplyPerson(
    val id: ConnectionId,
    val displayName: String,
    val handles: List<ChannelLink>,
    val confirmedFacts: List<Fact>,
) {
    init {
        require(handles.all { it.connectionId == id }) { "Every handle must belong to this person." }
        require(confirmedFacts.all { it.connectionId == id && it.confirmed }) {
            "Only confirmed facts belonging to this person may be loaded."
        }
    }

    /** Confirmed details formatted for the gateway request. */
    fun toProfileFacts(): List<ProfileFact> =
        confirmedFacts.map { ProfileFact(it.category.key, it.text) }

    /** Real name, confirmed nicknames and confirmed handles to hide from Gemini when masking is on. */
    fun namesToMask(): List<String> = buildList {
        add(displayName)
        confirmedFacts.filter { it.category == FactCategory.NICKNAME }.forEach { add(it.text) }
        handles.forEach { add(it.handle) }
    }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    override fun toString(): String =
        "ReplyPerson(id=${id.value}, handles=${handles.size}, confirmedFacts=${confirmedFacts.size})"
}

/**
 * A person Parlance matched automatically by confirmed username in a captured chat (issue #61 + #62).
 * Their profile is NOT used until the owner confirms. [toString] hides all personal text.
 */
data class DetectedPersonMatch(
    val id: ConnectionId,
    val displayName: String,
    val matchedHandle: String,
    val channel: Channel,
) {
    override fun toString(): String = "DetectedPersonMatch(id=${id.value})"
}

/** One row in the "Who is this?" picker list. [toString] shows only the ID and counts. */
data class PersonOption(
    val id: ConnectionId,
    val displayName: String,
    val handles: List<ChannelLink>,
    val nicknames: List<String>,
    val updatedAt: Instant,
) {
    override fun toString(): String =
        "PersonOption(id=${id.value}, handles=${handles.size}, nicknames=${nicknames.size})"
}

/** Why X Vault couldn't be read or written from the reply screen. */
enum class PersonVaultError {
    LOCKED,
    UNAVAILABLE,
}

/** Why creating a person on the spot didn't proceed. */
enum class CreatePersonError {
    NEED_NAME_OR_USERNAME,
    NEED_PLATFORM,
    INVALID_USERNAME,
    USERNAME_TAKEN,
    LOCKED,
    FAILED,
}

/** Platform choice when creating a person from the reply screen. [toString] omits typed site names. */
data class ReplyPlatformChoice(
    val listed: Channel? = null,
    val other: Boolean = false,
    val otherName: String = "",
) {
    val resolved: Channel?
        get() = if (other) ReplyPlatforms.channelForName(otherName) else listed

    override fun toString(): String = "ReplyPlatformChoice(listed=${listed != null}, other=$other)"
}

/**
 * In-window "Who is this?" picker and quick-create flow (never a dialog popup with text fields,
 * keeping keyboard room on the Fold8 cover screen and avoiding Robolectric popup layout loops).
 * Every [toString] omits personal text.
 */
sealed interface PersonPickerStep {
    data class ListPeople(
        val loading: Boolean = true,
        val people: List<PersonOption> = emptyList(),
        val query: String = "",
        val error: PersonVaultError? = null,
    ) : PersonPickerStep {
        val filtered: List<PersonOption>
            get() = people.filter { ReplyPersonSearch.matches(it, query) }

        override fun toString(): String =
            "ListPeople(loading=$loading, count=${people.size}, error=$error)"
    }

    data class CreatePerson(
        val name: String = "",
        val platform: ReplyPlatformChoice = ReplyPlatformChoice(listed = Channel.SMS),
        val handle: String = "",
        val error: CreatePersonError? = null,
        val busy: Boolean = false,
    ) : PersonPickerStep {
        override fun toString(): String = "CreatePerson(error=$error, busy=$busy)"
    }

    data class ConfirmLink(
        val personId: ConnectionId,
        val personName: String,
        val proposal: LinkProposal,
        val form: CreatePerson,
        val busy: Boolean = false,
    ) : PersonPickerStep {
        override fun toString(): String = "ConfirmLink(personId=${personId.value}, busy=$busy)"
    }
}

enum class LearnedFactStatus {
    OFFERED,
    SAVING,
    SAVED,
    DISMISSED,
    FAILED,
}

/**
 * One detail Gemini noticed in the chat, offered for the owner to save as an unconfirmed
 * suggestion on the chosen person's page (issue #62). [toString] hides the text.
 */
data class LearnedFactItem(
    val id: Int,
    val category: FactCategory,
    val text: String,
    val status: LearnedFactStatus = LearnedFactStatus.OFFERED,
) {
    override fun toString(): String = "LearnedFactItem(id=$id, category=$category, status=$status)"
}

/**
 * Platform list and channel matching consistent with `:feature:connections` so usernames linked in
 * People match chats read on the reply screen.
 */
internal object ReplyPlatforms {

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
    private val smsPackages = setOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
    )
    private val textMessageNames = setOf("text messages", "text message", "texts", "text", "sms", "messages")
    private val NOT_KEY = Regex("[^a-z0-9]+")
    private const val MAX_KEY_LENGTH = 100
    private const val SHORT_NAME_LENGTH = 3

    val choices: List<Channel> = listOf(Channel.SMS) + apps.map { (pkg, _) -> Channel(pkg) }

    fun appName(channel: Channel): String? = names[channel.key]

    fun channelForName(name: String): Channel? {
        val folded = ReplyPersonSearch.fold(name)
        if (folded.isEmpty()) return null
        apps.firstOrNull { (_, appName) -> ReplyPersonSearch.fold(appName) == folded }?.let { (pkg, _) ->
            return Channel(pkg)
        }
        if (folded in textMessageNames) return Channel.SMS
        val key = NOT_KEY.replace(folded, "-").take(MAX_KEY_LENGTH).trim('-')
        return if (key.isEmpty()) null else Channel(key)
    }

    fun displayName(channel: Channel, smsLabel: String): String =
        if (channel == Channel.SMS) smsLabel else appName(channel) ?: otherName(channel)

    fun otherName(channel: Channel): String {
        val key = channel.key
        if ('.' in key) return key
        if (key.length <= SHORT_NAME_LENGTH) return key.uppercase(Locale.ROOT)
        return key.split('-').filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }

    /**
     * Channels to check with `vault.findByChannel` for a chat read from [source]: exact app package
     * (or SMS for messaging apps), plus website domain and its short label (e.g. "sdc-com" and "sdc").
     */
    fun candidateChannels(source: ChatSource): List<Channel> = buildList {
        val site = source.site?.trim()?.takeIf { it.isNotEmpty() }
        if (site != null) {
            channelForName(site)?.let(::add)
            val base = site.substringBefore('.')
            if (base != site) channelForName(base)?.let(::add)
        } else {
            val app = source.app.trim().lowercase(Locale.ROOT)
            if (app in smsPackages) add(Channel.SMS)
            runCatching { Channel.forApp(app) }.getOrNull()?.let(::add)
            source.appName?.let(::channelForName)?.let(::add)
        }
    }.distinct()

    /** Default platform choice prefilled when creating a person from a captured chat. */
    fun defaultChoiceFor(source: ChatSource?): ReplyPlatformChoice {
        if (source == null) return ReplyPlatformChoice(listed = Channel.SMS)
        val site = source.site?.trim()?.takeIf { it.isNotEmpty() }
        if (site != null) {
            return ReplyPlatformChoice(listed = null, other = true, otherName = site)
        }
        val app = source.app.trim().lowercase(Locale.ROOT)
        if (app in smsPackages) return ReplyPlatformChoice(listed = Channel.SMS)
        val listed = choices.firstOrNull { it.key == app }
        if (listed != null) return ReplyPlatformChoice(listed = listed)
        val fallbackName = source.appName?.trim()?.takeIf { it.isNotEmpty() } ?: source.app
        return ReplyPlatformChoice(listed = null, other = true, otherName = fallbackName)
    }
}

/** Search matching for the "Who is this?" list, matching People's search rules (case/accent/@/digits). */
internal object ReplyPersonSearch {
    private val COMBINING = Regex("\\p{M}+")

    fun matches(person: PersonOption, query: String): Boolean {
        val needle = fold(query).removePrefix("@").trim()
        if (needle.isEmpty()) return true
        if (fold(person.displayName).contains(needle)) return true
        if (person.nicknames.any { fold(it).contains(needle) }) return true
        val digits = needle.filter { it in '0'..'9' }
        return person.handles.any { link ->
            fold(link.handle).removePrefix("@").contains(needle) ||
                (digits.length >= 3 && link.handle.filter { it in '0'..'9' }.contains(digits))
        }
    }

    fun fold(text: String): String {
        val decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        return COMBINING.replace(decomposed, "").lowercase(Locale.ROOT)
    }
}
