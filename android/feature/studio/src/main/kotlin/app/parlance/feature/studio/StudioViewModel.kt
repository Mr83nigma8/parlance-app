package app.parlance.feature.studio

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.PhotoShelf
import app.parlance.core.gateway.BackgroundCleaner
import app.parlance.core.gateway.BackgroundOutcome
import app.parlance.core.gateway.ChatImage
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.studio.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.*

/** Drag updates are transient until release. History contains recipes, never pixels. */
internal class Editor(val source: Source) {
    private val history = EditHistory()
    private var saved = EditStack.DEFAULT
    var stack by mutableStateOf(history.current)
        private set
    private var isNew by mutableStateOf(false)
    val dirty get() = isNew || (stack != saved && !stack.isIdentity)
    val canUndo get() = history.canUndo || history.current != stack
    val canRedo get() = history.canRedo && history.current == stack

    fun drag(value: EditStack) { stack = value }
    fun commit() { history.apply(stack) }

    fun change(operation: EditHistory.() -> EditStack) {
        commit()
        stack = history.operation()
    }

    fun markSaved() {
        saved = stack
        isNew = false
    }

    /** Not saved anywhere yet, even without an edit. */
    fun markNew() { isNew = true }

    fun crop(preset: AspectPreset) {
        val rotated = stack.rotationTurns % 2 != 0
        val image = source.original
        val bounds = CropRect.centeredForAspect(
            if (rotated) image.height else image.width,
            if (rotated) image.width else image.height,
            preset,
        )
        change { update { it.copy(crop = bounds) } }
    }

    fun enhance() {
        change {
            update {
                source.suggested.copy(
                    crop = it.crop, rotationTurns = it.rotationTurns, flipHorizontal = it.flipHorizontal,
                    flipVertical = it.flipVertical, straightenDeg = it.straightenDeg, intensity = it.intensity,
                    sharpness = it.sharpness, noiseReduction = it.noiseReduction,
                )
            }
        }
    }
}

@HiltViewModel
internal class StudioViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val photos: PhotoShelf,
    private val cleaner: BackgroundCleaner = BackgroundCleaner { BackgroundOutcome.Failed(GeminiProblem.Unavailable) },
) : ViewModel() {
    var editor by mutableStateOf<Editor?>(null)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set
    private var render: Job? = null
    private var askedFor: String? = null

    /** The photo and its edits as they were before Gemini cleaned the background. */
    private var beforeCleaning by mutableStateOf<Editor?>(null)
    val canPutBack get() = beforeCleaning != null && !busy

    fun open(uri: Uri) {
        if (busy) return
        work(R.string.studio_open_failed) {
            val source = withContext(Dispatchers.IO) { Source(uri, context.decodePhoto(uri, 1080)) }
            showPhoto(source)
        }
    }

    /** Opens photo [id] from Photos, once: folding the phone shows the screen again and mustn't undo his edits. */
    fun openFromPhotos(id: String) {
        if (busy || askedFor == id) return
        askedFor = id
        work(R.string.studio_open_failed) {
            val photo = LibraryPhoto(id, checkNotNull(photos.photo(id)))
            showPhoto(withContext(Dispatchers.IO) { Source(null, decodePhoto(photo.jpeg, 1080), photo) })
        }
    }

    fun onPickerMissing() {
        notice = R.string.studio_open_failed
    }

    fun showPhoto(source: Source) {
        beforeCleaning = null
        render?.cancel()
        editor = Editor(source)
        preview = source.original
    }

    fun edit(action: Editor.() -> Unit) {
        if (busy) return
        val current = editor ?: return
        val before = current.stack
        current.action()
        if (before == current.stack) return
        notice = null
        render?.cancel()
        val stack = current.stack
        if (stack.isIdentity) {
            preview = current.source.original
            return
        }
        render = viewModelScope.launch {
            safely(R.string.studio_render_failed) {
                // Coalesce rapid movements. A cancelled render cannot publish a stale image.
                delay(45)
                preview = withContext(renderer) { current.source.pixels.render(stack) }
            }
        }
    }

    fun save() {
        val current = editor ?: return
        if (busy) return
        current.commit()
        val snapshot = current.stack
        work(R.string.studio_save_failed) {
            withContext(Dispatchers.IO) { context.export(current.source, snapshot) }
            current.markSaved()
            notice = R.string.studio_saved
        }
    }

    /** Files the edited picture in Photos, beside the photo it came from. That one stays as it is. */
    fun addToPhotos() {
        val current = editor ?: return
        if (busy) return
        current.commit()
        val snapshot = current.stack
        work(R.string.studio_add_failed) {
            val jpeg = withContext(Dispatchers.IO) { context.editedJpeg(current.source, snapshot) }
            check(photos.add(jpeg, editOf = current.source.library?.id))
            current.markSaved()
            notice = R.string.studio_added
        }
    }

    /**
     * Sends the photo, with his edits, to Gemini to tidy what's behind him. Only pixels go, so not where it
     * was taken. The result is a new unsaved photo, and one tap puts his own back.
     */
    fun cleanBackground() {
        val current = editor ?: return
        if (busy) return
        current.commit()
        val snapshot = current.stack
        work(R.string.studio_clean_failed) {
            val sent = withContext(Dispatchers.IO) { context.editedJpeg(current.source, snapshot, SENT_SIDE) }
            when (val result = cleaner.cleanBackground(ChatImage("image/jpeg", sent))) {
                is BackgroundOutcome.Failed -> notice = when (result.problem) {
                    GeminiProblem.NoKey, GeminiProblem.KeyUnreadable, GeminiProblem.KeyRejected -> R.string.studio_clean_key
                    GeminiProblem.NoConnection -> R.string.studio_clean_offline
                    is GeminiProblem.DailyLimitReached, GeminiProblem.QuotaExhausted -> R.string.studio_clean_limit
                    GeminiProblem.NeedsUpdate, GeminiProblem.Blocked, GeminiProblem.Unavailable -> R.string.studio_clean_failed
                }
                is BackgroundOutcome.Cleaned -> {
                    val photo = LibraryPhoto(current.source.library?.id, result.picture.bytes)
                    val cleaned = withContext(Dispatchers.IO) { Source(null, decodePhoto(photo.jpeg, 1080), photo) }
                    showPhoto(cleaned)
                    editor?.markNew()
                    beforeCleaning = current
                    notice = R.string.studio_cleaned
                }
            }
        }
    }

    fun putBack() {
        val before = beforeCleaning ?: return
        if (busy) return
        beforeCleaning = null
        editor = before
        preview = before.source.original
        notice = null
        val stack = before.stack
        if (!stack.isIdentity) {
            render = viewModelScope.launch {
                safely(R.string.studio_render_failed) { preview = withContext(renderer) { before.source.pixels.render(stack) } }
            }
        }
    }

    private fun work(failure: Int, operation: suspend () -> Unit) {
        busy = true
        notice = null
        val previous = render
        viewModelScope.launch {
            try {
                previous?.join()
                safely(failure, operation)
            } finally {
                busy = false
            }
        }
    }

    private suspend fun safely(failure: Int, operation: suspend () -> Unit) {
        try {
            operation()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: OutOfMemoryError) {
            notice = R.string.studio_memory
        } catch (_: Exception) {
            notice = failure
        } catch (_: LinkageError) {
            notice = failure
        }
    }

    private val renderer = Dispatchers.Default.limitedParallelism(1)

    private companion object {
        /** As much detail as Gemini gives back. */
        const val SENT_SIDE = 2048
    }
}
