package app.parlance.feature.assist

import android.content.Context
import android.graphics.Bitmap
import app.parlance.core.common.ChatSource

/**
 * Where the bubble's pictures go (owner request, 2026-12-27). The app provides it, so nothing in this
 * module could send or store one: it hands each picture over, and the owner checks them on the same
 * screen as a screen recording he adds himself.
 */
interface ScreenPictures {
    /** Starts a new set of pictures of [source]'s screen. */
    fun begin(source: ChatSource): PictureStack

    /** Opens the screen where he checks the set finished last. */
    fun open(context: Context)
}

/** One set of pictures, from his first tap on the bubble to his second. In memory only. */
interface PictureStack {
    /** Pictures kept so far. */
    val count: Int

    /** No more fit. */
    val isFull: Boolean

    /** Looks at [picture], a software bitmap, and takes it over. Off the main thread, like the next two. */
    fun add(picture: Bitmap)

    /** Leaves the pictures for [ScreenPictures.open]. False when there are none. */
    fun finish(): Boolean

    /** Forgets them all. */
    fun cancel()
}
