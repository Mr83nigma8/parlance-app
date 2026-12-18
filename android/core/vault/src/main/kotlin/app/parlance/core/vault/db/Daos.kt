package app.parlance.core.vault.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import app.parlance.core.vault.db.entity.ChannelLinkEntity
import app.parlance.core.vault.db.entity.ConnectionEntity
import app.parlance.core.vault.db.entity.FactEntity
import app.parlance.core.vault.db.entity.SessionEntity

// The DAOs are internal: other modules reach the data only through ConnectionVault, which binds
// each request to one Connection. Every query on a Connection's data filters by connection_id,
// so a fact, link or session ID from another Connection matches nothing.

@Dao
internal interface ConnectionDao {
    @Insert
    suspend fun insert(connection: ConnectionEntity)

    @Query("SELECT * FROM connections WHERE id = :id")
    suspend fun get(id: String): ConnectionEntity?

    @Query("SELECT * FROM connections ORDER BY created_at, id")
    suspend fun all(): List<ConnectionEntity>

    @Query("SELECT version FROM connections WHERE id = :id")
    suspend fun version(id: String): Long?

    /** Records a change to one Connection. Returns 0 if it doesn't exist. */
    @Query("UPDATE connections SET version = version + 1, updated_at = :now WHERE id = :id")
    suspend fun touch(id: String, now: Long): Int

    @Query("UPDATE connections SET display_name = :displayName WHERE id = :id")
    suspend fun rename(id: String, displayName: String): Int

    @Query("DELETE FROM connections WHERE id = :id")
    suspend fun delete(id: String): Int
}

@Dao
internal interface ChannelLinkDao {
    @Insert
    suspend fun insert(link: ChannelLinkEntity)

    @Query("SELECT * FROM channel_links WHERE connection_id = :connectionId ORDER BY confirmed_at, id")
    suspend fun all(connectionId: String): List<ChannelLinkEntity>

    /** The one exact, confirmed link for a handle. Used only to find whose handle it is. */
    @Query("SELECT * FROM channel_links WHERE channel = :channel AND handle_key = :handleKey")
    suspend fun find(channel: String, handleKey: String): ChannelLinkEntity?

    @Query("DELETE FROM channel_links WHERE connection_id = :connectionId AND id = :id")
    suspend fun delete(connectionId: String, id: String): Int

    @Query("DELETE FROM channel_links WHERE connection_id = :connectionId")
    suspend fun deleteAll(connectionId: String): Int

    @Query("SELECT COUNT(*) FROM channel_links WHERE connection_id = :connectionId")
    suspend fun count(connectionId: String): Int

    @Query("SELECT COUNT(*) FROM channel_links WHERE connection_id = :connectionId AND id IN (:ids)")
    suspend fun countAmong(connectionId: String, ids: List<String>): Int

    @Query("UPDATE channel_links SET connection_id = :targetId WHERE connection_id = :sourceId")
    suspend fun moveAll(sourceId: String, targetId: String): Int

    @Query("UPDATE channel_links SET connection_id = :targetId WHERE connection_id = :sourceId AND id IN (:ids)")
    suspend fun move(sourceId: String, targetId: String, ids: List<String>): Int
}

@Dao
internal interface FactDao {
    @Insert
    suspend fun insert(fact: FactEntity)

    @Query("SELECT * FROM facts WHERE connection_id = :connectionId ORDER BY created_at, id")
    suspend fun all(connectionId: String): List<FactEntity>

    @Query("SELECT * FROM facts WHERE connection_id = :connectionId AND confirmed = 1 ORDER BY created_at, id")
    suspend fun confirmed(connectionId: String): List<FactEntity>

    @Query("SELECT * FROM facts WHERE connection_id = :connectionId AND id = :id")
    suspend fun get(connectionId: String, id: String): FactEntity?

    @Query(
        "UPDATE facts SET content = :content, provenance = :provenance, confirmed = 1, updated_at = :now " +
            "WHERE connection_id = :connectionId AND id = :id",
    )
    suspend fun correct(connectionId: String, id: String, content: String, provenance: String, now: Long): Int

    @Query("UPDATE facts SET confirmed = 1, updated_at = :now WHERE connection_id = :connectionId AND id = :id")
    suspend fun confirm(connectionId: String, id: String, now: Long): Int

    @Query("DELETE FROM facts WHERE connection_id = :connectionId AND id = :id")
    suspend fun delete(connectionId: String, id: String): Int

    @Query("DELETE FROM facts WHERE connection_id = :connectionId")
    suspend fun deleteAll(connectionId: String): Int

    @Query("SELECT COUNT(*) FROM facts WHERE connection_id = :connectionId")
    suspend fun count(connectionId: String): Int

    @Query("SELECT COUNT(*) FROM facts WHERE connection_id = :connectionId AND id IN (:ids)")
    suspend fun countAmong(connectionId: String, ids: List<String>): Int

    @Query("UPDATE facts SET connection_id = :targetId WHERE connection_id = :sourceId")
    suspend fun moveAll(sourceId: String, targetId: String): Int

    @Query("UPDATE facts SET connection_id = :targetId WHERE connection_id = :sourceId AND id IN (:ids)")
    suspend fun move(sourceId: String, targetId: String, ids: List<String>): Int
}

@Dao
internal interface SessionDao {
    @Insert
    suspend fun insert(session: SessionEntity)

    @Query("SELECT * FROM sessions WHERE connection_id = :connectionId ORDER BY started_at, id")
    suspend fun all(connectionId: String): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE connection_id = :connectionId AND id = :id")
    suspend fun get(connectionId: String, id: String): SessionEntity?

    /** Ends a session; a null [note] keeps the note it had. */
    @Query(
        "UPDATE sessions SET ended_at = :endedAt, note = COALESCE(:note, note) " +
            "WHERE connection_id = :connectionId AND id = :id",
    )
    suspend fun end(connectionId: String, id: String, endedAt: Long, note: String?): Int

    @Query("DELETE FROM sessions WHERE connection_id = :connectionId AND id = :id")
    suspend fun delete(connectionId: String, id: String): Int

    @Query("DELETE FROM sessions WHERE connection_id = :connectionId")
    suspend fun deleteAll(connectionId: String): Int

    @Query("SELECT COUNT(*) FROM sessions WHERE connection_id = :connectionId")
    suspend fun count(connectionId: String): Int

    @Query("SELECT COUNT(*) FROM sessions WHERE connection_id = :connectionId AND id IN (:ids)")
    suspend fun countAmong(connectionId: String, ids: List<String>): Int

    @Query("UPDATE sessions SET connection_id = :targetId WHERE connection_id = :sourceId")
    suspend fun moveAll(sourceId: String, targetId: String): Int

    @Query("UPDATE sessions SET connection_id = :targetId WHERE connection_id = :sourceId AND id IN (:ids)")
    suspend fun move(sourceId: String, targetId: String, ids: List<String>): Int
}
