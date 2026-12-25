package app.parlance.feature.photos

import app.parlance.core.common.PhotoShelf

/** Photos' encrypted library, for the photo editor and the camera. */
internal class LibraryShelf(private val store: PhotoStore) : PhotoShelf {
    override suspend fun photo(id: String): ByteArray? = store.jpeg(id)

    override suspend fun add(jpeg: ByteArray, editOf: String?): Boolean = store.shelve(jpeg, editOf)
}
