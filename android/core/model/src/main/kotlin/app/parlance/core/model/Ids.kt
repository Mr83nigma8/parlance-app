package app.parlance.core.model

import java.util.UUID

/**
 * A Connection's permanent internal ID: a random UUID, never made from a name or a handle and
 * never reused. Everything stored about a person is keyed to it, so two people with similar
 * names can't end up sharing data.
 */
@JvmInline
value class ConnectionId(val value: String) {
    init {
        require(isCanonicalUuid(value)) { "A ConnectionId is a lowercase UUID." }
    }

    companion object {
        /** A new, random ID. */
        fun random(): ConnectionId = ConnectionId(UUID.randomUUID().toString())
    }
}

/** The ID of one confirmed channel link. */
@JvmInline
value class ChannelLinkId(val value: String) {
    init {
        require(isCanonicalUuid(value)) { "A ChannelLinkId is a lowercase UUID." }
    }

    companion object {
        fun random(): ChannelLinkId = ChannelLinkId(UUID.randomUUID().toString())
    }
}

/** The ID of one fact or note. */
@JvmInline
value class FactId(val value: String) {
    init {
        require(isCanonicalUuid(value)) { "A FactId is a lowercase UUID." }
    }

    companion object {
        fun random(): FactId = FactId(UUID.randomUUID().toString())
    }
}

/** The ID of one conversation session. */
@JvmInline
value class SessionId(val value: String) {
    init {
        require(isCanonicalUuid(value)) { "A SessionId is a lowercase UUID." }
    }

    companion object {
        fun random(): SessionId = SessionId(UUID.randomUUID().toString())
    }
}

/** True for a UUID written exactly the way [UUID.toString] writes it: lowercase, with dashes. */
internal fun isCanonicalUuid(value: String): Boolean =
    value.length == UUID_LENGTH &&
        runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

private const val UUID_LENGTH = 36
