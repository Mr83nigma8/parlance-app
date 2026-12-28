package app.parlance.navigation

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.BuildConfig
import app.parlance.R
import app.parlance.core.model.ConnectionId
import app.parlance.di.appUpdater
import app.parlance.di.deliverReplyStart
import app.parlance.di.homeAgenda
import app.parlance.di.whoseTurn
import app.parlance.feature.dashboard.AgendaItem
import app.parlance.feature.dashboard.AgendaStep
import app.parlance.feature.keepintouch.WaitingForYou
import app.parlance.feature.reply.ReplyStart
import app.parlance.feature.welcome.HomeNote
import app.parlance.update.NewBuild
import app.parlance.update.UpdateState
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
    var waiting by remember { mutableStateOf<List<WaitingForYou>>(emptyList()) }
    LifecycleResumeEffect(Unit) {
        val reading = scope.launch {
            items = context.homeAgenda().items()
            waiting = context.whoseTurn().waitingForYou()
        }
        onPauseOrDispose { reading.cancel() }
    }
    val updater = remember(context) { context.appUpdater() }
    LifecycleResumeEffect(updater) {
        val looking = scope.launch { updater.look() }
        onPauseOrDispose { looking.cancel() }
    }
    val update = updateNote(updater.state) { build -> scope.launch { updater.update(build) } }
    val write = stringResource(R.string.home_note_write)
    val yourTurn = waiting.map { person ->
        val message = {
            context.deliverReplyStart(ReplyStart(ConnectionId(person.personId), null))
            onReply()
        }
        val since = DateUtils.getRelativeTimeSpanString(person.since.toEpochMilli(), System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS)
        HomeNote(stringResource(R.string.home_note_your_turn, person.name), stringResource(R.string.home_note_your_turn_since, since), message, write, message)
    }
    val getReady = stringResource(R.string.home_note_get_ready)
    return listOfNotNull(update) + yourTurn + items.map { item ->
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

/** A newer Parlance, first on the list until it's installed. */
@Composable
private fun updateNote(state: UpdateState, onUpdate: (NewBuild) -> Unit): HomeNote? {
    val build = when (state) {
        UpdateState.None -> return null
        is UpdateState.Ready -> state.build
        is UpdateState.Downloading -> state.build
        is UpdateState.Installing -> state.build
        is UpdateState.Failed -> state.build
    }
    val details = when (state) {
        is UpdateState.Downloading -> stringResource(R.string.update_downloading, state.percent)
        is UpdateState.Installing -> stringResource(R.string.update_installing)
        is UpdateState.Failed -> stringResource(R.string.update_failed)
        else -> stringResource(R.string.update_ready, build.number, BuildConfig.VERSION_CODE)
    }
    val canStart = state is UpdateState.Ready || state is UpdateState.Failed
    val start = { if (canStart) onUpdate(build) }
    return HomeNote(stringResource(R.string.update_title), details, start, stringResource(R.string.update_button).takeIf { canStart }, start)
}
