package app.parlance

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.ConversationSession
import app.parlance.core.model.Fact
import app.parlance.core.vault.ChannelLinkRepository
import app.parlance.core.vault.ConnectionScope
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.FactRepository
import app.parlance.core.vault.SessionRepository
import app.parlance.core.vault.di.VaultModule
import java.lang.reflect.Proxy
import java.time.Instant
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** TEST DATA. Keep Hilt, navigation, the screens and their ViewModels. Substitute only the
 * vault binding (SQLCipher is ARM-only) and Keystore key source in these Robolectric journeys.
 * Feature stores still read and write their real encrypted files.
 */
@Implements(VaultModule::class, isInAndroidSdk = false)
class JourneyVaultModule {
    @Implementation
    fun provideConnectionVault(@Suppress("UNUSED_PARAMETER") context: Context): ConnectionVault = JourneyVault()
}

@Implements(className = "app.parlance.core.security.AndroidKeystoreKey", isInAndroidSdk = false)
class JourneyKeystore {
    private var key: SecretKey? = null

    @Implementation
    fun existing(): SecretKey? = key

    @Implementation
    fun existingOrNew(): SecretKey = key ?: KeyGenerator.getInstance("AES").apply { init(256) }
        .generateKey().also { key = it }

    @Implementation
    fun delete() {
        key = null
    }
}

/** A test-only in-memory SQLite database. The fixture supplies a different confirmed handle
 * per row so a display-name lookup, a dropped ID or always taking the first row will fail.
 * No name, handle or message goes into a fixture file.
 */
internal class JourneyVault : ConnectionVault by unexpected<ConnectionVault>(), AutoCloseable {
    private val db = SQLiteDatabase.create(null).apply {
        execSQL("CREATE TABLE people (id TEXT PRIMARY KEY, display TEXT NOT NULL, link TEXT NOT NULL)")
    }

    /** Nobody here has a username. */
    override suspend fun findByChannel(channel: Channel, handle: String): ConnectionId? = null

    override suspend fun createConnection(displayName: String): Connection {
        val id = ConnectionId.random()
        val values = ContentValues().apply {
            put("id", id.value)
            put("display", displayName)
            put("link", ChannelLinkId.random().value)
        }
        db.insertOrThrow("people", null, values)
        return connections().single { it.id == id }
    }

    override suspend fun connections(): List<Connection> =
        db.rawQuery("SELECT id, display FROM people ORDER BY rowid", null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(Connection(ConnectionId(rows.getString(0)), rows.getString(1), Instant.EPOCH, Instant.EPOCH))
                }
            }
        }

    override suspend fun <T> withConnection(id: ConnectionId, block: suspend (ConnectionScope) -> T): T {
        val row = connections().single { it.id == id }
        val link = db.rawQuery("SELECT rowid, link FROM people WHERE id = ?", arrayOf(id.value)).use {
            check(it.moveToFirst())
            ChannelLink(
                ChannelLinkId(it.getString(1)), id, Channel.forApp("test.example"),
                "journey_test_" + it.getInt(0), Instant.EPOCH,
            )
        }
        return block(object : ConnectionScope by unexpected<ConnectionScope>() {
            override val connectionId = row.id
            override suspend fun connection() = row
            override val links = object : ChannelLinkRepository by unexpected<ChannelLinkRepository>() {
                override suspend fun all() = listOf(link)
            }
            override val facts = object : FactRepository by unexpected<FactRepository>() {
                override suspend fun all() = emptyList<Fact>()
                override suspend fun forAssistance() = emptyList<Fact>()
            }
            override val sessions = object : SessionRepository by unexpected<SessionRepository>() {
                override suspend fun all() = emptyList<ConversationSession>()
            }
        })
    }

    override fun close() = db.close()
}

/** Never silently answer a repository or keyboard call outside the exercised contract. */
internal inline fun <reified T : Any> unexpected(): T = Proxy.newProxyInstance(
    T::class.java.classLoader, arrayOf(T::class.java),
) { _, method, _ -> throw AssertionError("Unexpected test call to " + method.name) } as T
