package app.parlance.core.vault

import android.content.Context
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.db.VaultDatabase
import app.parlance.core.vault.db.buildVaultDatabase
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.robolectric.RuntimeEnvironment

/**
 * TEST ONLY: the vault on Robolectric's SQLite through AndroidSQLiteDriver. This database is NOT
 * encrypted, because SQLCipher's native library is built for Android and can't load on the JVM.
 * Everything above the driver is the code the app runs.
 */
internal class TestVault(val clock: MutableClock = MutableClock()) {
    private val context: Context = RuntimeEnvironment.getApplication()
    val file: File = context.getDatabasePath("vault-test-${UUID.randomUUID()}.db")
    val database: VaultDatabase = buildVaultDatabase(context, file, AndroidSQLiteDriver())
    val vault = RoomConnectionVault(openDatabase = { database }, clock = clock)

    fun close() = database.close()

    /** Runs [sql] around the vault and returns [column] of every row, as text. */
    suspend fun query(sql: String, column: Int = 0, vararg args: String): List<String> =
        database.useReaderConnection { connection ->
            connection.usePrepared(sql) { statement ->
                args.forEachIndexed { index, arg -> statement.bindText(index + 1, arg) }
                buildList { while (statement.step()) add(statement.getText(column)) }
            }
        }

    /** The tables that hold a Connection's data: those with a connection_id column. */
    suspend fun tablesWithConnectionColumn(): List<String> =
        userTables().filter { table -> "connection_id" in query("PRAGMA table_info($table)", 1) }

    /** Every table except SQLite's, Room's and Android's own bookkeeping tables. */
    suspend fun userTables(): List<String> =
        query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .filterNot { it.startsWith("sqlite_") || it in setOf("room_master_table", "android_metadata") }

    /** How many rows of [table] belong to [id], counted around the vault. */
    suspend fun countRows(table: String, id: ConnectionId): Long =
        query("SELECT COUNT(*) FROM $table WHERE connection_id = ?", 0, id.value).single().toLong()

    /** Whether any of the database's files (the database, its log and index) contain [text]. */
    fun filesContain(text: String): Boolean {
        val needle = text.toByteArray(Charsets.UTF_8)
        return file.parentFile?.listFiles().orEmpty()
            .filter { it.name.startsWith(file.name) }
            .any { it.readBytes().containsSequence(needle) }
    }

    private fun ByteArray.containsSequence(needle: ByteArray): Boolean =
        (0..size - needle.size).any { start -> needle.indices.all { this[start + it] == needle[it] } }
}

/** TEST ONLY: a clock the test moves by hand. Each reading is 1 ms later, so rows sort by creation. */
internal class MutableClock(private var now: Instant = Instant.parse("2026-12-17T12:00:00Z")) : Clock() {
    @Synchronized
    override fun instant(): Instant = now.also { now = now.plusMillis(1) }

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    @Synchronized
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

/**
 * TEST DATA: invented names, handles and app IDs. None of them belong to a real person or app.
 * The two names are deliberately close, like the specification's "Britney and Britisha" example.
 */
internal object TestPeople {
    const val QUILLARA = "Quillara Zentrevo"
    const val QUILLARIA = "Quillaria Zentrevo"
    const val QUILLARA_HANDLE = "@quillara.zentrevo"
    const val QUILLARIA_HANDLE = "@quillaria.zentrevo"

    /** Numbers from 555-0100 to 555-0199 are reserved for fiction. */
    const val FICTIONAL_PHONE = "+1 (555) 010-0142"

    val CHAT_APP = Channel.forApp("com.example.chatapp")
    val OTHER_APP = Channel.forApp("com.example.otherapp")
}

/** TEST DATA: a Connection with a confirmed handle, one fact the user typed and one session. */
internal suspend fun ConnectionVault.createPerson(name: String, handle: String): ConnectionId {
    val person = createConnection(name)
    confirmLink(proposeLink(person.id, TestPeople.CHAT_APP, handle))
    withConnection(person.id) { scope ->
        scope.facts.add(FactCategory.FAVORITE, "$name likes lemon tart (invented)", Provenance.USER_ENTERED)
        scope.sessions.start(TestPeople.CHAT_APP, "Invented note about talking with $name")
    }
    return person.id
}

/** Runs [block] and returns what it threw, failing if it threw nothing or something else. */
internal inline fun <reified T : Throwable> expectFailure(block: () -> Unit): T {
    val thrown = try {
        block()
        null
    } catch (e: Throwable) {
        e
    }
    if (thrown !is T) {
        val got = thrown?.javaClass?.simpleName ?: "nothing"
        throw AssertionError("Expected ${T::class.java.simpleName} but got $got", thrown)
    }
    return thrown
}
