package app.parlance.feature.chatcheck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.NextStep
import app.parlance.core.shield.Severity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tag of [ChatSignals]. */
const val CHAT_SIGNALS_TAG = "chat_signals"

/** Enough to act on. Chat check lists them all. */
private const val MOST_CONCERNS = 3

/**
 * Chat check in short, for Reply ideas: anything to be careful about, and what he could do next. It's
 * worked out on the phone again whenever the chat changes, and nothing about the chat is kept. Nothing
 * shows until a sender is known. [action] goes under the next step, such as choosing a goal that fits it.
 */
@Composable
fun ChatSignals(messages: List<ChatMessage>, modifier: Modifier = Modifier, action: @Composable (NextStep) -> Unit = {}) {
    val found by produceState<ChatCheck?>(null, messages) {
        value = withContext(Dispatchers.Default) { attempt { checkMessages(messages) } }
    }
    val check = found ?: return
    if (check.momentum.balance.run { meMessageCount + themMessageCount } == 0) return
    val concerns = check.findings.filter { it.severity != Severity.INFO }.distinctBy { it.explanation }
    val next = check.momentum.nextSteps.firstOrNull()
    if (concerns.isEmpty() && next == null) return
    OutlinedCard(modifier.fillMaxWidth().testTag(CHAT_SIGNALS_TAG).semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Heading(stringResource(R.string.chat_check_next))
            if (concerns.isNotEmpty()) {
                if (check.protectMoneyOrCodes) {
                    Text(
                        stringResource(R.string.chat_check_protect),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                concerns.take(MOST_CONCERNS).forEach { Text(it.explanation, style = MaterialTheme.typography.bodyMedium) }
                Text(
                    stringResource(R.string.chat_check_pause),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (next != null) {
                Text(
                    stringResource(check.labelOf(next.step)),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Hint(next.reason.explanation)
                if (concerns.isEmpty()) action(next.step)
            }
        }
    }
}
