package app.parlance.feature.photos

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.gateway.ChatImage
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.PhotoRater
import app.parlance.core.gateway.PhotoRatingLimits
import app.parlance.core.gateway.PhotoRatingOutcome
import app.parlance.core.gateway.PhotoRatingRequest
import app.parlance.core.gateway.PhotoToRate
import app.parlance.core.photolib.Category
import app.parlance.core.photolib.CategoryType
import app.parlance.core.photolib.Edit
import app.parlance.core.photolib.PhotoRef
import app.parlance.core.photolib.Refusal
import app.parlance.core.photolib.Source
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class PhotosTab { LIBRARY, CHECK, RATINGS, LINEUP }

/** [LOCKED]: photos are saved but can't be opened, so nothing may be added or changed. */
internal enum class PhotosAccess { OPENING, OPEN, LOCKED }

internal enum class WorkKind { ADDING, CHECKING, SCANNING, RATING, SAVING_TO_GALLERY }

/** The one long job that runs at a time. */
internal data class Work(val kind: WorkKind, val done: Int, val all: Int, val secondsLeft: Long? = null) {
    val remaining: Int get() = (all - done).coerceAtLeast(0)
}

internal enum class UndoOffer { REMOVED, MOVED }

/** The photo whose page is open, and the category it was opened from. */
internal data class SelectedPhoto(val id: String, val category: Category)

/** A photo that was checked but isn't in the library. It's in memory only. [face]: a scan saw one in it. */
internal class Candidate(
    val photo: Uri,
    val check: PhotoCheck,
    val thumbnail: Bitmap,
    val nearCopy: Boolean,
    val face: Boolean = false,
)

/** What happened, in words the screen picks. */
internal sealed interface PhotosNotice {
    data object NoPicker : PhotosNotice
    data object NotSaved : PhotosNotice
    data object CategoryFull : PhotosNotice
    data object AlreadyThere : PhotosNotice
    data object CategoryExists : PhotosNotice
    data class Added(val added: Int, val leftOut: Int, val unreadable: Int) : PhotosNotice
    data object NeedsAccess : PhotosNotice
    data object NotListed : PhotosNotice
    data class Scanned(val photos: Int, val suggested: Int, val unreadable: Int, val onlySome: Boolean) : PhotosNotice
    data class Checked(val leftOut: Int, val unreadable: Int) : PhotosNotice
    data class Rated(val rated: Int, val missed: Int) : PhotosNotice
    data class SavedToGallery(val saved: Int, val asked: Int) : PhotosNotice
    data class Gemini(val problem: GeminiProblem) : PhotosNotice
}

/**
 * His photos (issue #140). The library, the checks, the ratings and the lineup are kept encrypted by
 * [PhotoStore]; nothing is put in saved state or logged. Photos go to Gemini only from [onRate].
 * Folding the phone keeps this ViewModel, so work carries on.
 */
@HiltViewModel
class PhotosViewModel @Inject constructor(
    private val store: PhotoStore,
    private val rater: PhotoRater,
    private val cap: DailyRequestCap,
    private val gallery: PhotoGallery,
    private val phone: PhonePhotos,
) : ViewModel() {

    internal var access by mutableStateOf(PhotosAccess.OPENING)
        private set
    internal var data by mutableStateOf(PhotosData())
        private set
    internal var tab by mutableStateOf(PhotosTab.LIBRARY)
        private set
    internal var work by mutableStateOf<Work?>(null)
        private set
    internal var notice by mutableStateOf<PhotosNotice?>(null)
        private set
    internal var undo by mutableStateOf<UndoOffer?>(null)
        private set
    internal var selected by mutableStateOf<SelectedPhoto?>(null)
        private set

    /** Checked photos that aren't in the library, best first. */
    internal var candidates by mutableStateOf<List<Candidate>>(emptyList())
        private set
    internal var chosen by mutableStateOf<Set<Uri>>(emptySet())
        private set
    internal var toRate by mutableStateOf<Set<String>>(emptySet())
        private set

    /** The lineup slot he's choosing a photo for. */
    internal var choosingSlot by mutableStateOf<Int?>(null)
        private set

    private var opened = false

    /** One reference, so closing takes back the same one that opening gave. */
    private val filing: (NewPhoto, String?) -> Boolean = { new, editOf -> onFinished(new, editOf) }
    private var addingTo: Category? = null
    private var job: Job? = null
    private var undoTimer: Job? = null
    private var saved = true

    /** Removed photos whose files wait until he can no longer undo it. */
    private var removed: Set<String> = emptySet()

    internal fun open() {
        if (opened) return
        opened = true
        viewModelScope.launch {
            val loaded = store.open(filing)
            if (loaded == null) {
                access = PhotosAccess.LOCKED
            } else {
                data = loaded
                access = PhotosAccess.OPEN
            }
        }
    }

    // Changing and saving

    private fun save() {
        val now = data
        viewModelScope.launch {
            saved = store.save(now)
            if (!saved) notice = PhotosNotice.NotSaved
        }
    }

    private fun change(next: PhotosData) {
        data = next
        save()
    }

    /** Applies an edit of the library, or explains why not. [and] changes what's kept beside it. */
    private fun commit(edit: Edit, offer: UndoOffer? = null, and: (PhotosData) -> PhotosData = { it }): Boolean {
        val refusal = edit.refusal
        if (refusal != null) {
            notice = when (refusal) {
                Refusal.FULL -> PhotosNotice.CategoryFull
                Refusal.ALREADY_IN_CATEGORY -> PhotosNotice.AlreadyThere
                Refusal.DUPLICATE_CATEGORY -> PhotosNotice.CategoryExists
                else -> null
            }
            return false
        }
        settleUndo()
        notice = null
        undo = offer
        change(and(data.copy(library = edit.library)))
        if (offer != null) {
            undoTimer = viewModelScope.launch {
                delay(UNDO_MILLIS)
                settleUndo()
            }
        }
        return true
    }

    /** Undo is over: what was removed is deleted for good. If saving failed, the files stay until the next start. */
    private fun settleUndo() {
        undoTimer?.cancel()
        undo = null
        if (removed.isEmpty()) return
        if (saved) store.deleteSoon(removed)
        removed = emptySet()
        data = data.trimmed()
    }

    internal fun onUndo() {
        if (undo == null) return
        // A photo that moved back is no longer where its page was opened from.
        if (undo == UndoOffer.MOVED) selected = null
        val edit = data.library.undo()
        undoTimer?.cancel()
        undo = null
        removed = emptySet()
        if (edit.refusal == null) change(data.copy(library = edit.library))
    }

    // The library

    internal fun onTab(next: PhotosTab) {
        tab = next
        notice = null
        choosingSlot = null
    }

    internal fun onSelect(id: String, category: Category) {
        selected = SelectedPhoto(id, category)
    }

    internal fun onCloseSelected() {
        selected = null
    }

    /** He's about to pick photos for [category]. */
    internal fun onAddTo(category: Category) {
        addingTo = category
    }

    internal fun onPickedToAdd(photos: List<Uri>) {
        val category = addingTo ?: return
        addingTo = null
        addAll(photos.distinct(), category)
    }

    private fun addAll(photos: List<Uri>, category: Category) {
        if (photos.isEmpty() || access != PhotosAccess.OPEN) return
        val fitting = photos.take(maxOf(0, data.library.roomIn(category)))
        if (fitting.isEmpty()) {
            notice = PhotosNotice.CategoryFull
            return
        }
        start(WorkKind.ADDING, fitting.size) {
            var added = 0
            fitting.forEachIndexed { index, photo ->
                work = Work(WorkKind.ADDING, index, fitting.size)
                val new = store.add(photo) ?: return@forEachIndexed
                // Android's picker doesn't say whether a photo came from the phone or Google Photos.
                val ref = PhotoRef(new.id, Source.DEVICE, System.currentTimeMillis(), new.takenAtMillis)
                if (commit(data.library.add(ref, category)) { it.copy(checks = it.checks + (new.id to new.check)) }) {
                    added++
                    candidates = candidates.filter { it.photo != photo }
                    chosen = chosen - photo
                } else {
                    store.deleteSoon(setOf(new.id))
                }
            }
            notice = PhotosNotice.Added(added, leftOut = photos.size - fitting.size, unreadable = fitting.size - added)
        }
    }

    /** The photo editor or the camera finished a picture while Photos is open underneath. An edit then shows in the photo's place. */
    private fun onFinished(new: NewPhoto, editOf: String?): Boolean {
        if (access != PhotosAccess.OPEN) return false
        val category = data.library.placeFor(editOf) ?: return false
        val open = selected
        if (!commit(data.library.addFinished(new, category, editOf)) { it.copy(checks = it.checks + (new.id to new.check)) }) return false
        if (editOf != null && open?.id == editOf) selected = SelectedPhoto(new.id, category)
        return true
    }

    internal fun onPickerMissing() {
        notice = PhotosNotice.NoPicker
    }

    internal fun onAddCategory(name: String) {
        val trimmed = name.trim().take(MAX_CATEGORY_NAME).trim()
        if (trimmed.isEmpty() || access != PhotosAccess.OPEN) return
        val taken = data.library.categories.any { it.name?.lowercase(Locale.ROOT) == trimmed.lowercase(Locale.ROOT) }
        if (taken) notice = PhotosNotice.CategoryExists else commit(data.library.addCategory(Category(CategoryType.CUSTOM, trimmed)))
    }

    /** Lets a category hold the most it can. */
    internal fun onMakeRoom(category: Category) {
        commit(data.library.setLimit(category, MOST_IN_CATEGORY))
    }

    internal fun onFavorite(id: String) {
        val photo = data.library.photo(id) ?: return
        commit(data.library.favorite(id, !photo.favorite))
    }

    internal fun onMainPhoto(id: String) {
        val next = id.takeIf { it != data.library.primaryId }
        commit(data.library.setPrimary(next)) { it.copy(pins = it.pins.filterValues { pinned -> pinned != next }) }
    }

    /** Moves the open photo one place, [by] -1 or 1, in the category it was opened from. */
    internal fun onReorder(by: Int) {
        val open = selected ?: return
        val place = data.library.photos(open.category).indexOfFirst { it.ref.id == open.id }
        if (place >= 0) commit(data.library.reorder(open.category, open.id, place + by))
    }

    internal fun onMove(to: Category) {
        val open = selected ?: return
        if (commit(data.library.move(open.id, open.category, to), UndoOffer.MOVED)) selected = open.copy(category = to)
    }

    internal fun onAlsoShowIn(category: Category) {
        val open = selected ?: return
        commit(data.library.file(open.id, category))
    }

    internal fun onRemove() {
        val open = selected ?: return
        if (commit(data.library.remove(open.id), UndoOffer.REMOVED)) {
            removed = setOf(open.id)
            toRate = toRate - open.id
            selected = null
        }
    }

    internal suspend fun thumbnail(id: String): Bitmap? = store.thumbnail(id)

    internal suspend fun picture(id: String): Bitmap? = store.picture(id)

    // Checking on the phone

    internal fun onPickedToCheck(photos: List<Uri>) {
        val batch = photos.distinct().take(MOST_TO_CHECK)
        if (batch.isEmpty()) return
        start(WorkKind.CHECKING, batch.size) {
            // Only the measurements and small pictures stay in memory.
            val checked = batch.mapIndexedNotNull { index, photo ->
                work = Work(WorkKind.CHECKING, index, batch.size)
                store.check(photo)?.let { photo to it }
            }
            val spares = nearCopies(checked.map { (photo, result) -> photo to result.check }).spares()
            candidates = checked
                .map { (photo, result) -> Candidate(photo, result.check, result.thumbnail, nearCopy = photo in spares) }
                .sortedWith(compareBy<Candidate> { it.nearCopy }.thenByDescending { it.check.score })
            chosen = candidates.filter { !it.nearCopy && it.check.score >= LOWEST_USABLE_SCORE }.take(SHORTLIST).map { it.photo }.toSet()
            val leftOut = photos.distinct().size - batch.size
            val unreadable = batch.size - checked.size
            if (leftOut > 0 || unreadable > 0) notice = PhotosNotice.Checked(leftOut, unreadable)
        }
    }

    /** Whether Android already lets Parlance read every photo, so there's nothing to ask first. */
    internal fun canScanAll(): Boolean = phone.access() == PhoneAccess.ALL

    /**
     * Checks every photo on the phone, a few at a time, and suggests the best. Only numbers about each
     * photo are kept, and they're saved along the way, so stopping loses nothing. Nothing is sent.
     */
    internal fun onScan() {
        if (access != PhotosAccess.OPEN) return
        start(WorkKind.SCANNING, 0) {
            val allowed = phone.access()
            if (allowed == PhoneAccess.NONE) {
                notice = PhotosNotice.NeedsAccess
                return@start
            }
            val photos = phone.list()
            if (photos == null) {
                notice = PhotosNotice.NotListed
                return@start
            }
            val scanned = HashMap(store.loadScan())
            // With access to only some, the others may still be there.
            if (allowed == PhoneAccess.ALL) scanned.keys.retainAll(photos.map { it.key }.toSet())
            val cached = photos.count { it.key in scanned }
            val pending = photos.asSequence().filter { it.key !in scanned }.iterator()
            var attempts = 0
            var unreadable = 0
            work = Work(WorkKind.SCANNING, cached, photos.size)
            val started = SystemClock.elapsedRealtime()
            var accessLost = false
            try {
                store.scanBudget().use { budget ->
                    scanPending(pending, budget::limit, read = { store.scan(it.photo) }) { photo, result ->
                        if (result == null) {
                            if (phone.access() == PhoneAccess.NONE) {
                                accessLost = true
                                throw AccessLostException()
                            }
                            unreadable++
                        } else {
                            scanned[photo.key] = result
                        }
                        attempts++
                        val done = cached + attempts
                        val seconds = scanSecondsLeft(attempts, photos.size - done, SystemClock.elapsedRealtime() - started)
                        work = Work(WorkKind.SCANNING, done, photos.size, seconds)
                        if (attempts % SAVE_SCAN_EVERY == 0) store.saveScan(scanned)
                    }
                }
                val best = store.rankScan(photos, scanned, data.checks.values.map { it.hash }, MOST_SUGGESTED)
                suggest(best, scanned)
                unreadable += best.size - candidates.size
            } catch (_: AccessLostException) {
                accessLost = true
            } finally {
                store.saveScan(scanned)
            }
            notice = if (accessLost) {
                PhotosNotice.NeedsAccess
            } else {
                PhotosNotice.Scanned(photos.size, candidates.size, unreadable, onlySome = allowed == PhoneAccess.SOME)
            }
        }
    }

    /** Opens a scan's best photos to show them, and ticks the first ones, with a face if any have one. */
    private suspend fun suggest(best: List<PhonePhoto>, scanned: MutableMap<String, ScannedPhoto>) {
        candidates = best.mapIndexedNotNull { index, photo ->
            work = Work(WorkKind.CHECKING, index, best.size)
            val face = (scanned[photo.key]?.faces ?: 0) > 0
            val preview = store.scanPreview(photo.photo)
            if (preview == null) {
                if (phone.access() == PhoneAccess.NONE) throw AccessLostException()
                scanned.remove(photo.key)
                return@mapIndexedNotNull null
            }
            Candidate(photo.photo, preview.check, preview.thumbnail, nearCopy = false, face = face)
        }
        val faces = candidates.filter { it.face }
        chosen = faces.ifEmpty { candidates }.take(SHORTLIST).map { it.photo }.toSet()
    }

    private class AccessLostException : Exception()

    internal fun onChoose(photo: Uri) {
        chosen = if (photo in chosen) chosen - photo else chosen + photo
    }

    internal fun onAddChosen(category: Category) = addAll(candidates.map { it.photo }.filter { it in chosen }, category)

    internal fun onForgetCandidates() {
        candidates = emptyList()
        chosen = emptySet()
    }

    // Ratings

    internal fun onTickToRate(id: String) {
        toRate = if (id in toRate) toRate - id else toRate + id
    }

    internal fun onTickUnrated() {
        val rated = data.ratings.map { it.photoId }.toSet()
        toRate = data.library.ids.filter { it !in rated }.toSet()
    }

    internal val rateRequests: Int get() = (toRate.size + PhotoRatingLimits.MAX_PHOTOS - 1) / PhotoRatingLimits.MAX_PHOTOS

    /** Requests left today, from the phone's own daily limit. */
    internal val requestsLeft: Int get() = cap.status().let { maxOf(0, it.limit - it.used) }

    /** Sends the ticked photos to Gemini, up to ten in a request. After a problem, only unrated ones stay ticked. */
    internal fun onRate() {
        val requests = data.library.ids.filter { it in toRate }.chunked(PhotoRatingLimits.MAX_PHOTOS)
        if (requests.isEmpty()) return
        start(WorkKind.RATING, requests.size) {
            var rated = 0
            var missed = 0
            for ((done, ids) in requests.withIndex()) {
                work = Work(WorkKind.RATING, done, requests.size)
                val sent = ids.mapNotNull { id ->
                    val category = data.library.ratedAs(id)
                    store.jpegForGemini(id)?.let { Triple(id, category, PhotoToRate(ChatImage("image/jpeg", it), category?.forGemini())) }
                }
                val request = PhotoRatingRequest.of(sent.map { it.third })
                if (request == null) {
                    missed += ids.size
                    continue
                }
                when (val outcome = rater.ratePhotos(request)) {
                    is PhotoRatingOutcome.Failed -> {
                        notice = PhotosNotice.Gemini(outcome.problem)
                        return@start
                    }
                    is PhotoRatingOutcome.Rated -> {
                        // One that he removed meanwhile has nowhere to go.
                        val new = outcome.ratings
                            .map { sent[it.photo].let { (id, category, _) -> it.toSaved(id, category) } }
                            .filter { data.library.photo(it.photoId) != null }
                        change(data.copy(ratings = keepLatest(data.ratings + new)))
                        toRate = toRate - new.map { it.photoId }.toSet()
                        rated += new.size
                        missed += ids.size - new.size
                    }
                }
            }
            notice = PhotosNotice.Rated(rated, missed)
        }
    }

    private fun keepLatest(ratings: List<SavedRating>): List<SavedRating> =
        ratings.groupBy { it.photoId }.values.flatMap { it.takeLast(MOST_RATINGS) }

    // The lineup

    internal fun lineup(): Lineup = data.lineup(Instant.now())

    internal fun onSlots(count: Int) {
        if (count != data.slots) change(data.copy(slots = count))
    }

    internal fun onChooseForSlot(slot: Int?) {
        choosingSlot = slot
    }

    /** Keeps [id] in [slot]. The first slot is the main photo, so pinning there picks that. */
    internal fun onPin(slot: Int, id: String) {
        choosingSlot = null
        if (slot == 0) {
            if (id != data.library.primaryId) onMainPhoto(id)
            return
        }
        if (id == data.library.primaryId) commit(data.library.setPrimary(null))
        change(data.copy(pins = data.pins.filterValues { it != id } + (slot to id)))
    }

    internal fun onUnpin(slot: Int) {
        if (slot == 0) commit(data.library.setPrimary(null)) else change(data.copy(pins = data.pins - slot))
    }

    internal fun onSaveLineup() {
        val ids = lineup().slots.map { it.photoId }
        if (ids.isEmpty()) return
        start(WorkKind.SAVING_TO_GALLERY, ids.size) {
            val started = System.currentTimeMillis()
            var count = 0
            ids.forEachIndexed { index, id ->
                work = Work(WorkKind.SAVING_TO_GALLERY, index, ids.size)
                val jpeg = store.jpeg(id)
                if (jpeg != null && gallery.save(jpeg, "Parlance_lineup_${started}_${index + 1}.jpg")) count++
            }
            notice = PhotosNotice.SavedToGallery(count, ids.size)
        }
    }

    // Working and moving around

    private fun start(kind: WorkKind, all: Int, block: suspend () -> Unit) {
        if (work != null) return
        notice = null
        work = Work(kind, 0, all)
        job = viewModelScope.launch {
            try {
                block()
            } finally {
                work = null
            }
        }
    }

    /** Stops after the photo or request that's under way. What's already done is kept, except an unfinished check. */
    internal fun onCancel() {
        job?.cancel()
    }

    /** One step back. False when there's nothing left to go back to here. */
    internal fun onBack(): Boolean {
        when {
            selected != null && tab == PhotosTab.LIBRARY -> selected = null
            choosingSlot != null -> choosingSlot = null
            tab != PhotosTab.LIBRARY -> onTab(PhotosTab.LIBRARY)
            else -> return false
        }
        return true
    }

    override fun onCleared() {
        store.close(filing)
        if (saved) store.deleteSoon(removed)
        onForgetCandidates()
    }

    internal companion object {
        const val MOST_TO_CHECK = 100
        const val MOST_IN_CATEGORY = 10
        const val SHORTLIST = 10
        const val MOST_SUGGESTED = 60
        private const val SAVE_SCAN_EVERY = 200
        const val UNDO_MILLIS = 30_000L
        private const val MOST_RATINGS = 10
        private const val MAX_CATEGORY_NAME = 40
    }
}
