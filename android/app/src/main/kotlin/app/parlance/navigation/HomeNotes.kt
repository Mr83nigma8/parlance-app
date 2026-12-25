package app.parlance.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.R
import app.parlance.core.model.ConnectionId
import app.parlance.di.deliverReplyStart
import app.parlance.di.homeAgenda
import app.parlance.feature.dashboard.AgendaItem
import app.parlance.feature.dashboard.AgendaStep
import app.parlance.feature.reply.ReplyStart
import app.parlance.feature.welcome.HomeNote
import kotlinx.coroutines.launch

/**
 * What's coming up, for the home screen, read again each time it shows. It's kept in memory only, and who
 * it's about goes to the next screen in memory too, never in a navigation key, which Android saves.
 *
 * @param onReply opens Reply ideas, which picks up who and what from the in-memory hand-off.
 * @param onGetReady opens questions for a date with this person, or with someone who isn't in People.
 */
@Composable
internal fun rememberHomeNotes(onOpen: () -> Unit, onReply: () -> Unit, onGetReady: (ConnectionId?) -> Unit): List<HomeNote> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<AgendaItem>>(emptyList()) }
    LifecycleResumeEffect(Unit) {
        val reading = scope.launch { items = context.homeAgenda().items() }
        onPauseOrDispose { reading.cancel() }
    }
    val write = stringResource(R.string.home_note_write)
    val getReady = stringResource(R.string.home_note_get_ready)
    return items.map { item ->
        val person = item.personId?.let { ConnectionId(it) }
        val close = {
            items = items - item
            scope.launch { context.homeAgenda().close(item.key) }
            Unit
        }
        val message = {
            context.deliverReplyStart(ReplyStart(person, item.topic))
            onReply()
        }
        when (item.step) {
            AgendaStep.OPEN -> HomeNote(item.title, item.whenText, onOpen)
            AgendaStep.GET_READY -> HomeNote(item.title, item.whenText, onOpen, getReady, { onGetReady(person) })
            AgendaStep.WISH -> HomeNote(item.title, item.whenText, onOpen, write, message)
            AgendaStep.FOLLOW_UP -> HomeNote(item.title, item.whenText, onOpen, write, message, onDismiss = close)
        }
    }
}
