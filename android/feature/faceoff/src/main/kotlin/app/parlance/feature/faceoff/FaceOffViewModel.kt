package app.parlance.feature.faceoff

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.*

/** ImageDecoder applies EXIF orientation before returning a software-readable bitmap. */
internal fun Context.decodePhoto(uri: Uri, limit: Int): Bitmap {
    require(uri.scheme == "content")
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        val scale = limit.toDouble() / maxOf(info.size.width, info.size.height)
        if (scale < 1) {
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
}

internal class PairImages(val first: Bitmap, val second: Bitmap)

@HiltViewModel
internal class FaceOffViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: FaceOffStore,
) : ViewModel() {
    var purpose by mutableStateOf(Purpose.MAIN)
    var friend by mutableStateOf(false)
    var archive by mutableStateOf<Archive?>(null)
        private set
    var result by mutableStateOf<Result?>(null)
        private set
    var pair by mutableStateOf<PairImages?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    var passed by mutableStateOf(false)
        private set

    init { reload() }

    fun reload() = work { store.load() }

    fun onPickerMissing() {
        error = R.string.faceoff_error
    }

    fun start(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.distinct().size != uris.size || uris.size !in 3..20) {
            error = R.string.faceoff_count
            return
        }
        val round = Round(uris.size, purpose, friend)
        passed = false
        work {
            store.begin(round) { index ->
                val bitmap = context.decodePhoto(uris[index - 1], 1080)
                try {
                    val out = ByteArrayOutputStream()
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out))
                    out.toByteArray()
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }

    fun pass() { passed = true }

    fun pick(expected: Pair<Int, Int>, winner: Int?) {
        val round = archive?.active ?: return
        if ((round.locked && !passed) || expected != result?.next) return
        update(round, round.pick(expected, winner))
    }

    fun undo() {
        val round = archive?.active ?: return
        if (round.picks.isEmpty() || (round.friend && !round.locked)) return
        update(round, round.undo())
    }

    private fun update(before: Round, after: Round) = work {
        store.update {
            check(it.active == before)
            it.copy(active = after)
        }
    }

    fun finish(save: Boolean) {
        val round = archive?.active ?: return
        if (!round.locked) work {
            val next = store.closeRound(round, save)
            passed = false
            friend = false
            next
        }
    }

    private fun work(change: suspend () -> Archive) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val next = change()
                archive = next
                val round = next.active
                pair = null
                result = round?.analyze()
                val match = result?.next
                if (round != null && match != null) {
                    pair = PairImages(store.photo(round, match.first), store.photo(round, match.second))
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = R.string.faceoff_error
            } catch (_: LinkageError) {
                error = R.string.faceoff_error
            } catch (_: OutOfMemoryError) {
                error = R.string.faceoff_memory
            } finally {
                busy = false
            }
        }
    }

    suspend fun thumbnail(round: Round, index: Int): Bitmap? = try {
        store.photo(round, index, small = true)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
