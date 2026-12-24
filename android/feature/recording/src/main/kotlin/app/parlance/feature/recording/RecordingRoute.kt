package app.parlance.feature.recording

import android.net.Uri
import androidx.navigation3.runtime.NavKey
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable

/**
 * Navigation key for the screen recording screen. Android saves navigation keys, so it holds at most
 * [personId], a person's random X Vault ID, and never a video's address. [forStyle] is for teaching
 * Parlance how the owner writes.
 */
@Serializable
data class RecordingRoute(val personId: String? = null, val forStyle: Boolean = false) : NavKey

/** Passes the address of a video shared into Parlance to the recording screen: in memory, handed over once. */
@Singleton
class RecordingInbox @Inject constructor() {
    private var pending: Uri? = null

    @Synchronized
    fun deliver(video: Uri) {
        pending = video
    }

    /** The waiting address, which is then forgotten. Null if there's none. */
    @Synchronized
    fun take(): Uri? = pending.also { pending = null }

    @Synchronized
    override fun toString(): String = "RecordingInbox(waiting: ${pending != null})"
}
