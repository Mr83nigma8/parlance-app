package app.parlance.feature.keepintouch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.model.ConnectionId
import app.parlance.core.vault.ConnectionVault
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import javax.inject.Inject
import kotlinx.coroutines.*

internal val timeFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

@HiltViewModel
internal class KeepInTouchViewModel @Inject constructor(
    private val vault: ConnectionVault,
    private val store: KeepInTouchStore,
) : ViewModel() {
    var data by mutableStateOf<Overview?>(null)
        private set
    var chosen by mutableStateOf<ConnectionId?>(null)
        private set
    var whenWritten by mutableStateOf("")
    var error by mutableStateOf<Int?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun choose(id: ConnectionId?) {
        chosen = id
        whenWritten = ""
        error = null
    }

    fun refresh() = load()

    fun record(id: ConnectionId, choice: Choice, earlier: Boolean = false) {
        load(id, choice, if (earlier) whenWritten else null)
    }

    private fun load(id: ConnectionId? = null, choice: Choice? = null, typed: String? = null) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val now = ZonedDateTime.now()
                val at = if (typed == null) now.toInstant() else try {
                    val local = LocalDateTime.parse(typed.trim(), timeFormat)
                    local.atOffset(now.zone.rules.getValidOffsets(local).single()).toInstant()
                } catch (_: Exception) {
                    error = R.string.keepintouch_invalid
                    return@launch
                }
                val list = vault.people()
                val ids = list.map { it.id.value }.toSet()
                val result = store.update { old ->
                    val changed = if (id != null && id.value in ids && choice != null) {
                        if (typed != null && (at > now.toInstant() || at.toEpochMilli() < (old.turns[id.value]?.at ?: Long.MIN_VALUE))) throw BadTime()
                        old.change(id.value, choice, now, at)
                    } else old
                    changed.reconcile(ids, now)
                }
                data = Overview(list, result, now)
                if (choice != null || chosen?.value?.let { it !in ids } == true) choose(null)
            } catch (_: BadTime) {
                error = R.string.keepintouch_invalid
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                unavailable()
            } catch (_: LinkageError) {
                unavailable()
            } finally {
                busy = false
            }
        }
    }

    fun open(id: ConnectionId, reply: (ConnectionId) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val current = vault.person(id, 0)
                if (current == null) {
                    busy = false
                    refresh()
                    return@launch
                }
                reply(current.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                unavailable()
            } catch (_: LinkageError) {
                unavailable()
            } finally {
                busy = false
            }
        }
    }

    private fun unavailable() {
        data = null
        choose(null)
        error = R.string.keepintouch_unavailable
    }
}

private class BadTime : Exception()
