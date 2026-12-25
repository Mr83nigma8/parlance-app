package app.parlance.feature.pose

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.PhotoShelf
import app.parlance.core.pose.PoseInstructionType
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlinx.coroutines.*

@HiltViewModel
internal class PoseViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val photos: PhotoShelf,
) : ViewModel() {
    var front by mutableStateOf(true)
        private set
    var timer by mutableStateOf(3)
    var burst by mutableStateOf(false)
    var spoken by mutableStateOf(false)
    var automatic by mutableStateOf(false)
    var countdown by mutableStateOf<Int?>(null)
        private set
    var notice by mutableStateOf<Int?>(null)
    var instruction by mutableStateOf<PoseInstructionType?>(null)
    var saving by mutableStateOf(false)
        private set
    var binding by mutableStateOf(0)
        private set
    private val shots = mutableStateListOf<Bitmap>()
    val pictures: List<Bitmap> get() = shots
    private var active: Job? = null

    fun swap() {
        stop()
        front = !front
        binding++
    }

    fun retry() {
        notice = null
        binding++
    }

    fun stop() {
        active?.cancel()
        active = null
        countdown = null
        automatic = false
        instruction = null
    }

    /** Only one timed series per tap or explicit opt-in, even if readiness persists. */
    fun start(capture: suspend () -> Bitmap, timedSeries: Boolean = false) {
        if (active != null || shots.isNotEmpty()) return
        automatic = timedSeries
        notice = null
        val count = if (burst || timedSeries) 3 else 1
        countdown = timer
        active = viewModelScope.launch {
            try {
                repeat(count) { index ->
                    if (index == 0 || timedSeries) {
                        for (seconds in timer downTo 1) {
                            countdown = seconds
                            delay(1000)
                        }
                        countdown = 0
                    } else {
                        delay(350)
                    }
                    val shot = capture()
                    ensureActive()
                    shots.add(shot)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                notice = R.string.pose_failed
            } catch (_: LinkageError) {
                notice = R.string.pose_failed
            } catch (_: OutOfMemoryError) {
                notice = R.string.pose_memory
            } finally {
                if (isActive) {
                    automatic = false
                    countdown = null
                    active = null
                }
            }
        }
    }

    fun discard() {
        if (!saving && shots.isNotEmpty()) shots.removeAt(0)
    }

    /** Saves the shot to the gallery. */
    fun keep() = put(R.string.pose_saved, R.string.pose_save_failed) { context.saveCopy(it) }

    /** Files the shot in Photos, encrypted, instead of in the gallery. */
    fun addToPhotos() = put(R.string.pose_added, R.string.pose_add_failed) { photo ->
        val out = ByteArrayOutputStream()
        check(photo.compress(Bitmap.CompressFormat.JPEG, 95, out))
        check(photos.add(out.toByteArray()))
    }

    private fun put(done: Int, failed: Int, store: suspend (Bitmap) -> Unit) {
        if (saving) return
        val photo = shots.firstOrNull() ?: return
        saving = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store(photo) }
                shots.removeAt(0)
                notice = done
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                notice = failed
            } catch (_: LinkageError) {
                notice = failed
            } catch (_: OutOfMemoryError) {
                notice = R.string.pose_memory
            } finally {
                saving = false
            }
        }
    }

    override fun onCleared() {
        stop()
        shots.clear()
    }
}
