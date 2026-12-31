package app.parlance.feature.reply

import app.parlance.core.gateway.PreparedReplyRequest
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplySpice
import kotlinx.coroutines.CompletableDeferred

/**
 * TEST FAKE, for tests only: answers every request with [outcome] and records what was asked.
 * The app itself never shows made-up suggestions.
 */
class FakeReplyRepository(var outcome: ReplyOutcome = ReplyOutcome.Unavailable) : ReplyRepository {

    val requests = mutableListOf<PreparedReplyRequest>()

    /** Given first, one for each request, before [outcome]. */
    val first = ArrayDeque<ReplyOutcome>()

    /** Hotter requests than this are refused, as Gemini's safety filters might. */
    var blocksAbove: ReplySpice = ReplySpice.HOT

    /** When set, answers wait until it completes, as a slow network would. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome {
        requests += request
        gate?.await()
        return if (request.spice > blocksAbove) ReplyOutcome.Blocked else first.removeFirstOrNull() ?: outcome
    }
}
