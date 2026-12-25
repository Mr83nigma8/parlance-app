package app.parlance.core.common

/** The encrypted library in Photos, as the photo editor and the camera see it. */
interface PhotoShelf {
    /** The saved copy of photo [id] as a JPEG, or null if it's gone or can't be opened. */
    suspend fun photo(id: String): ByteArray?

    /**
     * Adds a finished picture: an edit of photo [editOf], filed beside it, or else a new photo under
     * Everyday. Nothing already there changes. False if it couldn't be added, because there's no room
     * or the library can't be opened.
     */
    suspend fun add(jpeg: ByteArray, editOf: String? = null): Boolean
}
