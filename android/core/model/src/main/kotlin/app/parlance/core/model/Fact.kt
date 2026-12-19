package app.parlance.core.model

import java.time.Instant

/**
 * Something known about a Connection, such as a note, a favorite food or a birthday, labeled with
 * where it came from. Facts the user didn't enter stay unconfirmed until the user confirms them,
 * and assistance leaves unconfirmed facts out. [toString] shows only IDs.
 */
data class Fact(
    val id: FactId,
    val connectionId: ConnectionId,
    val category: FactCategory,
    /** Personal text. */
    val text: String,
    val provenance: Provenance,
    /** The user confirmed this fact. Facts the user entered are always confirmed. */
    val confirmed: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(provenance != Provenance.USER_ENTERED || confirmed) {
            "A fact the user entered is confirmed."
        }
    }

    override fun toString(): String = "Fact(id=${id.value}, connectionId=${connectionId.value})"

    companion object {
        const val MAX_TEXT_LENGTH = 2_000
    }
}

/** Where a fact came from. [key] is what's stored, so the names here can change freely. */
enum class Provenance(val key: String) {
    /** Typed or chosen by the user. */
    USER_ENTERED("user"),

    /** Taken from a file the user imported, such as a chat export. */
    IMPORTED("imported"),

    /** Worked out by Parlance, for example by AI, rather than stated by the user. */
    INFERRED("inferred"),
    ;

    companion object {
        fun fromKey(key: String): Provenance? = entries.firstOrNull { it.key == key }
    }
}

/**
 * What a fact is about, from the X Vault profile in the specification (§10). [key] is what's
 * stored: keys never change, and a key this version doesn't know reads as [OTHER].
 */
enum class FactCategory(val key: String) {
    NOTE("note"),
    NICKNAME("nickname"),
    BIRTHDAY("birthday"),
    /** A favorite that isn't a color or a food. */
    FAVORITE("favorite"),
    INTEREST("interest"),
    ACTIVITY("activity"),
    DATE_IDEA("date_idea"),
    EVENT("event"),
    PREFERENCE("preference"),
    GOAL("goal"),
    OTHER("other"),
    FAVORITE_COLOR("favorite_color"),
    FAVORITE_FOOD("favorite_food"),
    HOBBY("hobby"),
    ;

    companion object {
        fun fromKey(key: String): FactCategory? = entries.firstOrNull { it.key == key }
    }
}
