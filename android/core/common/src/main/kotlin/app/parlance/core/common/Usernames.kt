package app.parlance.core.common

import java.util.Locale

/**
 * One of the owner's own usernames (issue #61): the name he goes by on [platform], such as a
 * website's domain or an app's name. Settings keeps them encrypted on the phone. Parlance uses them
 * only to tell which messages are his, and never logs them: [toString] shows neither part.
 */
data class OwnUsername(val platform: String, val username: String) {
    override fun toString(): String = "OwnUsername(${platform.length} and ${username.length} characters)"
}

/** The owner's usernames on each platform (Settings, My usernames), kept encrypted on the phone. */
interface MyUsernames {
    /** Every saved username, oldest first; empty when none are saved, null when they're saved but can't be read. */
    suspend fun load(): List<OwnUsername>?

    /** Saves [usernames] in place of the saved ones, cleaned with [Usernames.clean]. False if they couldn't be stored. */
    suspend fun save(usernames: List<OwnUsername>): Boolean
}

/** How usernames are compared, cleaned and spotted in a chat that was read from the screen. */
object Usernames {
    const val MAX_PLATFORM_LENGTH = 40
    const val MAX_USERNAME_LENGTH = 40

    /** Usernames kept at most: far more than one person uses. */
    const val MAX_SAVED = 50

    /** Shortest text counted as a username found on screen. */
    private const val MIN_FOUND_LENGTH = 3

    /** Letters, digits, `_`, `.` and `-`, starting and ending with a letter, digit or `_`. An optional `@` first. */
    private val shape = Regex("""@?[\p{L}\p{N}_](?:[\p{L}\p{N}_.\-]*[\p{L}\p{N}_])?""")
    private val digit = Regex("""\p{N}""")
    private val joiner = Regex("""[\p{L}\p{N}][_.\-][\p{L}\p{N}]""")
    private val innerCapital = Regex("""\p{Ll}.*\p{Lu}|\p{Lu}.*\p{Ll}.*\p{Lu}""")

    /** "Name: message", as some web chats write each line. */
    private val prefixed = Regex("""^(\S{1,${MAX_USERNAME_LENGTH + 1}})\s*:\s+(\S.*)$""")

    /** The form two usernames are compared in: no `@` in front, any capitals. */
    fun key(name: String): String = name.trim().removePrefix("@").lowercase(Locale.ROOT)

    /** True if [a] and [b] are the same username, ignoring capitals and a leading `@`. */
    fun same(a: String?, b: String?): Boolean = a != null && b != null && key(a).isNotEmpty() && key(a) == key(b)

    /**
     * True if [text] looks like a username rather than a word someone wrote: one word of letters,
     * digits, `_`, `.` or `-`, such as "Velvet_Fox", "MOONL1GHT" or "SamTheMan", but not "Hey",
     * "haha" or "LOL". It has a digit, a `_`, `.` or `-` between letters, a leading `@`, or capitals
     * after a small letter. A guess: the owner confirms it with That's me or That's them.
     */
    fun looksLikeUsername(text: String): Boolean {
        val t = text.trim()
        val bare = t.removePrefix("@")
        if (bare.length !in MIN_FOUND_LENGTH..MAX_USERNAME_LENGTH || !shape.matches(t)) return false
        if (bare.none { it.isLetter() }) return false
        return t.startsWith("@") || digit.containsMatchIn(bare) || joiner.containsMatchIn(bare) || innerCapital.containsMatchIn(bare)
    }

    /** The name before "name: message" when it looks like a username, else null. */
    fun prefixName(text: String): String? =
        prefixed.find(text.trim())?.groupValues?.get(1)?.takeIf { looksLikeUsername(it) }

    /** [text] without "[name]:" at its start, or null if it doesn't start that way or nothing follows. */
    fun withoutPrefix(text: String, name: String): String? {
        val match = prefixed.find(text.trim()) ?: return null
        return match.groupValues[2].trim().takeIf { same(match.groupValues[1], name) && it.isNotEmpty() }
    }

    /**
     * Trimmed, without blank or overlong ones, each platform and username pair once (ignoring
     * capitals), at most [MAX_SAVED], in their order.
     */
    fun clean(usernames: List<OwnUsername>): List<OwnUsername> = usernames
        .map { OwnUsername(it.platform.trim(), it.username.trim()) }
        .filter {
            it.platform.isNotEmpty() && it.platform.length <= MAX_PLATFORM_LENGTH &&
                key(it.username).isNotEmpty() && it.username.length <= MAX_USERNAME_LENGTH
        }
        .distinctBy { it.platform.lowercase(Locale.ROOT) to key(it.username) }
        .take(MAX_SAVED)
}
