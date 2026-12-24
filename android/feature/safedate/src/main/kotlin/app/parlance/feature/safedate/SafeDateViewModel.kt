package app.parlance.feature.safedate

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@HiltViewModel
internal class SafeDateViewModel @Inject constructor(private val timer: TimerService) : ViewModel() {
    var draft by mutableStateOf(Draft())
    var snapshot by mutableStateOf<TimerSnapshot?>(null)
        private set
    var error by mutableStateOf<Int?>(null)
    var running by mutableStateOf(false)
        private set
    private var pending: Session? = null

    fun prepare(requestPermission: () -> Unit) {
        if (running || snapshot == null || snapshot?.session != null) return
        try {
            pending = draft.build(Instant.now())
            requestPermission()
        } catch (_: Exception) {
            error = R.string.safedate_invalid
        }
    }

    fun activate() {
        val session = pending ?: return
        pending = null
        sync(start = session)
    }

    fun sync(action: Action? = null, start: Session? = null) {
        if (running) return
        val previous = snapshot?.session
        running = true
        viewModelScope.launch {
            try {
                val result = timer.sync(start, action, previous?.token)
                if ((previous == null) != (result.session == null)) draft = Draft()
                snapshot = result
                if (start != null || action != null || error == R.string.safedate_problem) error = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = R.string.safedate_problem
            } catch (_: LinkageError) {
                error = R.string.safedate_problem
            } finally {
                running = false
            }
        }
    }
}
