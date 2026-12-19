package app.parlance.feature.reply

import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ChatReader
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.PreparedSortRequest
import app.parlance.core.gateway.ScreenshotReading
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.gateway.Speaker
import kotlinx.coroutines.CompletableDeferred

/**
 * TEST FAKE, for tests only: answers readings with [readOutcome] and works out senders with
 * [sortAnswer], recording what was asked. By default every unknown sender becomes [Speaker.THEM]
 * and the rest stay as they were. The app itself never shows made-up readings.
 */
class FakeChatReader(
    var readOutcome: ChatReadOutcome = ChatReadOutcome.Failed(GeminiProblem.Unavailable),
    var sortAnswer: (PreparedSortRequest) -> SenderSortOutcome = { request ->
        SenderSortOutcome.Sorted(request.lines.map { it.speaker ?: Speaker.THEM })
    },
) : ChatReader {

    val readings = mutableListOf<ScreenshotReading>()
    val sortRequests = mutableListOf<PreparedSortRequest>()

    /** When set, answers wait until it completes, as a slow network would. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun readScreenshots(reading: ScreenshotReading): ChatReadOutcome {
        readings += reading
        gate?.await()
        return readOutcome
    }

    override suspend fun sortSenders(request: PreparedSortRequest): SenderSortOutcome {
        sortRequests += request
        gate?.await()
        return sortAnswer(request)
    }
}
