package app.parlance.core.common

/**
 * Tells Keep in touch whose turn it is with someone in People, so he doesn't have to log it. Only the
 * person's random ID, how many of his messages wait for an answer and the time are ever passed on.
 */
interface TurnLog {
    /** A chat with [personId] was read, and it ends with [unanswered] messages of his: 0 when it's his turn. */
    suspend fun chatRead(personId: String, unanswered: Int)

    /** He took a reply back to his chat with [personId]. */
    suspend fun answered(personId: String)
}

/** Logs nothing. */
object NoTurnLog : TurnLog {
    override suspend fun chatRead(personId: String, unanswered: Int) = Unit
    override suspend fun answered(personId: String) = Unit
}
