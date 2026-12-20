package app.parlance.core.photolib

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val DEFAULT_LIMIT = 8
private const val HISTORY_LIMIT = 10
private const val VERSION = 1
private val limits = 5..10
private val builtIns = CategoryType.entries.filterNot { it == CategoryType.CUSTOM }.map { Category(it) }

@Serializable
private data class Album(
    val category: Category,
    val limit: Int = DEFAULT_LIMIT,
    val ids: List<String> = emptyList(),
) {
    override fun toString() = "Album(redacted)"
}

@Serializable
private data class Snapshot(
    val version: Int,
    val albums: List<Album>,
    val photos: List<Photo>,
    val primary: String? = null,
) {
    override fun toString() = "Snapshot(redacted)"

    fun validate() {
        require(version == VERSION)
        val categories = albums.map { it.category }.toSet()
        require(categories.size == albums.size && categories.containsAll(builtIns))
        val byId = photos.associateBy { it.ref.id }
        require(byId.size == photos.size && (primary == null || primary in byId))
        for (album in albums) {
            require(album.limit in limits && album.ids.size <= album.limit)
            require(album.ids.distinct().size == album.ids.size)
        }
        require(albums.flatMap { it.ids }.toSet() == byId.keys)
        for (photo in photos) {
            val id = photo.ref.id
            require(photo.originalId == null || photo.enhancedId == null)
            photo.originalId?.let { require(it != id && byId[it]?.enhancedId == id) }
            photo.enhancedId?.let { require(it != id && byId[it]?.originalId == id) }
        }
    }
}

/**
 * Persistent library. PRIMARY holds candidates, while primaryId selects at most one photo
 * across the whole library. Versions count as individual entries and have independent consent.
 * The ten previous snapshots share unchanged data and stay in memory only.
 */
class PhotoLibrary private constructor(
    private val state: Snapshot,
    private val history: List<Snapshot> = emptyList(),
) {
    val primaryId: String? get() = state.primary
    val undoCount: Int get() = history.size
    val categories: List<Category> get() = state.albums.map { it.category }

    private fun album(category: Category) = state.albums.find { it.category == category }
    fun limit(category: Category): Int? = album(category)?.limit
    fun photo(id: String): Photo? = state.photos.find { it.ref.id == id }
    fun photos(category: Category): List<Photo> = album(category)?.ids.orEmpty().map { checkNotNull(photo(it)) }

    fun compare(a: String, b: String): Comparison? {
        if (a == b) return null
        return Comparison(photo(a) ?: return null, photo(b) ?: return null)
    }

    private fun refuse(reason: Refusal) = Edit(this, refusal = reason)

    private fun apply(change: Change, next: Snapshot): Edit {
        if (state == next) return refuse(Refusal.UNCHANGED)
        val previous = history.takeLast(HISTORY_LIMIT - 1) + state
        return Edit(PhotoLibrary(next, previous), change)
    }

    fun undo(): Edit {
        val previous = history.lastOrNull() ?: return refuse(Refusal.NOTHING_TO_UNDO)
        return Edit(PhotoLibrary(previous, history.dropLast(1)), Change.UNDONE)
    }

    fun addCategory(category: Category, limit: Int = DEFAULT_LIMIT): Edit {
        if (album(category) != null) return refuse(Refusal.DUPLICATE_CATEGORY)
        if (limit !in limits) return refuse(Refusal.INVALID_LIMIT)
        return apply(Change.CATEGORY_ADDED, state.copy(albums = state.albums + Album(category, limit)))
    }

    fun setLimit(category: Category, limit: Int): Edit {
        val current = album(category) ?: return refuse(Refusal.UNKNOWN_CATEGORY)
        if (limit !in limits) return refuse(Refusal.INVALID_LIMIT)
        if (limit < current.ids.size) return refuse(Refusal.FULL)
        return apply(Change.LIMIT_SET, state.copy(albums = state.albums.map {
            if (it == current) it.copy(limit = limit) else it
        }))
    }

    /** To add an enhancement, supply its unpaired original. Both links change atomically. */
    fun add(ref: PhotoRef, category: Category, originalId: String? = null): Edit {
        if (photo(ref.id) != null) return refuse(Refusal.DUPLICATE_ID)
        val target = album(category) ?: return refuse(Refusal.UNKNOWN_CATEGORY)
        if (target.ids.size >= target.limit) return refuse(Refusal.FULL)
        if (originalId != null) {
            val original = photo(originalId) ?: return refuse(Refusal.UNKNOWN_PHOTO)
            if (original.originalId != null || original.enhancedId != null) return refuse(Refusal.ALREADY_LINKED)
        }
        val linked = state.photos.map {
            if (it.ref.id == originalId) it.copy(enhancedId = ref.id) else it
        }
        return apply(Change.ADDED, state.copy(
            photos = linked + Photo(ref, originalId = originalId),
            albums = state.albums.map { if (it == target) it.copy(ids = it.ids + ref.id) else it },
        ))
    }

    /** File in another category without consuming a second photo ID. */
    fun file(id: String, to: Category): Edit = transfer(id, null, to)

    /** Preserve memberships outside the source and target. An existing target entry keeps its position. */
    fun move(id: String, from: Category, to: Category): Edit = transfer(id, from, to)

    private fun transfer(id: String, from: Category?, to: Category): Edit {
        if (photo(id) == null) return refuse(Refusal.UNKNOWN_PHOTO)
        val target = album(to) ?: return refuse(Refusal.UNKNOWN_CATEGORY)
        if (from != null) {
            val source = album(from) ?: return refuse(Refusal.UNKNOWN_CATEGORY)
            if (id !in source.ids) return refuse(Refusal.NOT_IN_CATEGORY)
            if (from == to) return refuse(Refusal.UNCHANGED)
        }
        if (id in target.ids && from == null) return refuse(Refusal.ALREADY_IN_CATEGORY)
        if (id !in target.ids && target.ids.size >= target.limit) return refuse(Refusal.FULL)
        return apply(if (from == null) Change.FILED else Change.MOVED, state.copy(
            albums = state.albums.map {
                when {
                    it.category == from -> it.copy(ids = it.ids - id)
                    it.category == to && id !in it.ids -> it.copy(ids = it.ids + id)
                    else -> it
                }
            },
        ))
    }

    /** Position is the final zero-based index. */
    fun reorder(category: Category, id: String, position: Int): Edit {
        val current = album(category) ?: return refuse(Refusal.UNKNOWN_CATEGORY)
        if (id !in current.ids) return refuse(Refusal.NOT_IN_CATEGORY)
        if (position !in current.ids.indices) return refuse(Refusal.INVALID_POSITION)
        val order = current.ids.toMutableList().apply {
            remove(id)
            add(position, id)
        }
        return apply(Change.REORDERED, state.copy(albums = state.albums.map {
            if (it == current) it.copy(ids = order) else it
        }))
    }

    fun favorite(id: String, value: Boolean): Edit =
        update(id, Change.FAVORITE_SET) { it.copy(favorite = value) }

    /** Call only after the owner explicitly submits this particular version. No upload takes place. */
    fun markSubmitted(id: String): Edit = update(id, Change.SUBMITTED) { it.copy(submitted = true) }

    private fun update(id: String, change: Change, edit: (Photo) -> Photo): Edit {
        if (photo(id) == null) return refuse(Refusal.UNKNOWN_PHOTO)
        return apply(change, state.copy(photos = state.photos.map { if (it.ref.id == id) edit(it) else it }))
    }

    fun setPrimary(id: String?): Edit {
        if (id != null && photo(id) == null) return refuse(Refusal.UNKNOWN_PHOTO)
        return apply(Change.PRIMARY_SET, state.copy(primary = id))
    }

    fun remove(id: String): Edit {
        val item = photo(id) ?: return refuse(Refusal.UNKNOWN_PHOTO)
        val removed = setOfNotNull(id, item.originalId, item.enhancedId)
        return apply(Change.REMOVED, state.copy(
            primary = state.primary?.takeUnless { it in removed },
            photos = state.photos.filterNot { it.ref.id in removed },
            albums = state.albums.map { it.copy(ids = it.ids - removed) },
        ))
    }

    /** Private payload for the storage layer. Do not log it. */
    fun toJson(): String = Json.encodeToString(state)

    companion object {
        fun empty() = PhotoLibrary(Snapshot(VERSION, builtIns.map { Album(it) }, emptyList()))

        /** Reject unknown formats and broken references without exposing parser input in exceptions. */
        fun fromJson(json: String): PhotoLibrary? = try {
            val snapshot = Json.decodeFromString<Snapshot>(json)
            snapshot.validate()
            PhotoLibrary(snapshot)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
