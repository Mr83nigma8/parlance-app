package app.parlance.core.vault.db.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

// The vault's rows. Every table that holds a Connection's data has a connection_id column, and
// every query on it filters by that column. Each toString() shows only IDs, so no row's personal
// text can reach a log. Times are milliseconds since 1970 (UTC).

/** One Connection. */
@Entity(tableName = "connections")
internal data class ConnectionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** Goes up with every change to this Connection or its data; proposals check it. */
    val version: Long,
) {
    override fun toString(): String = "ConnectionEntity(id=$id)"
}

/** A confirmed handle. The unique index lets each handle in an app belong to one Connection only. */
@Entity(
    tableName = "channel_links",
    indices = [
        Index(value = ["connection_id"]),
        Index(value = ["channel", "handle_key"], unique = true),
    ],
)
internal data class ChannelLinkEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "connection_id") val connectionId: String,
    val channel: String,
    val handle: String,
    @ColumnInfo(name = "handle_key") val handleKey: String,
    @ColumnInfo(name = "confirmed_at") val confirmedAt: Long,
) {
    override fun toString(): String = "ChannelLinkEntity(id=$id, connectionId=$connectionId)"
}

/** A fact or note, with its provenance key and whether the user confirmed it. */
@Entity(tableName = "facts", indices = [Index(value = ["connection_id"])])
internal data class FactEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "connection_id") val connectionId: String,
    val category: String,
    val content: String,
    val provenance: String,
    val confirmed: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
) {
    override fun toString(): String = "FactEntity(id=$id, connectionId=$connectionId)"
}

/** A conversation session. */
@Entity(tableName = "sessions", indices = [Index(value = ["connection_id"])])
internal data class SessionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "connection_id") val connectionId: String,
    val channel: String?,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    val note: String?,
) {
    override fun toString(): String = "SessionEntity(id=$id, connectionId=$connectionId)"
}
