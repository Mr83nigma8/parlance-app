package app.parlance.feature.keepintouch

import app.parlance.core.common.TurnLog
import app.parlance.core.model.ConnectionId
import app.parlance.core.vault.ConnectionVault
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** Someone who wrote last, so it's his turn. [toString] leaves out who. */
class WaitingForYou internal constructor(val personId: String, val name: String, val since: Instant) {
    override fun toString(): String = "WaitingForYou()"
}

/**
 * Whose turn it is, worked out from the chats he has Parlance read (owner-delegated, 2026-12-28), so he
 * doesn't have to log it. Only the person's random ID, a count and a time are kept, encrypted like the
 * rest of Keep in touch: never a message.
 */
class WhoseTurn @Inject internal constructor(
    private val vault: ConnectionVault,
    private val store: KeepInTouchStore,
) : TurnLog {

    override suspend fun chatRead(personId: String, unanswered: Int) {
        quietly { store.update { it.chatRead(personId, unanswered, Instant.now()) } }
    }

    override suspend fun answered(personId: String) {
        quietly { store.update { it.answered(personId, Instant.now()) } }
    }

    /** People who wrote last within the past week, the latest first, for the home screen. Empty if they can't be read. */
    suspend fun waitingForYou(now: ZonedDateTime = ZonedDateTime.now()): List<WaitingForYou> = quietly {
        val earliest = now.toInstant().minus(Duration.ofDays(RECENT_DAYS)).toEpochMilli()
        store.load().turns.filterValues { turn ->
            turn.unanswered == 0 && !turn.done && turn.at >= earliest && (turn.snoozeUntil ?: 0) <= now.toInstant().toEpochMilli()
        }.entries.sortedByDescending { it.value.at }.take(MOST).mapNotNull { (id, turn) ->
            vault.person(ConnectionId(id), 0)?.let { WaitingForYou(id, it.name, Instant.ofEpochMilli(turn.at)) }
        }
    }.orEmpty()

    /** This only helps along the way: whatever goes wrong here must never get in the way of a reply or the home screen. */
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }

    private companion object {
        const val RECENT_DAYS = 7L
        const val MOST = 2
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface WhoseTurnModule {
    @Binds
    fun turnLog(turns: WhoseTurn): TurnLog
}
