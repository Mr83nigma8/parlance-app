package app.parlance.core.common

/**
 * Carries one thing from one screen to another, in memory only: never on disk, in saved state, in an
 * Intent or in logs. It's handed over once, and one nobody takes within [timeToLiveMillis] is dropped.
 * Thread-safe.
 */
open class Handoff<T : Any>(
    private val timeToLiveMillis: Long = ConversationHandoff.DEFAULT_TIME_TO_LIVE_MILLIS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var pending: T? = null
    private var offeredAt = 0L

    /** Keeps [thing] for whoever takes it, in place of anything already waiting. */
    @Synchronized
    fun offer(thing: T) {
        pending = thing
        offeredAt = clock()
    }

    /** What's waiting, which is then forgotten here. Null if there's nothing or it has expired. */
    @Synchronized
    fun take(): T? {
        val thing = pending?.takeIf { clock() - offeredAt <= timeToLiveMillis }
        pending = null
        return thing
    }

    @Synchronized
    override fun toString(): String = "Handoff(waiting: ${pending != null})"
}

/** One thing a profile says, in one of the categories replies use, such as "hobby". [toString] leaves the text out. */
data class ProfileLine(val category: String, val text: String) {
    override fun toString(): String = "ProfileLine(${text.length} characters)"
}

/**
 * Someone's profile, read from pictures the owner checked, to write first messages about. [toString]
 * shows only how much it says.
 *
 * @property personId the person in People it was opened for, as their random ID, or null.
 * @property username their username, and [platform] the app or website it's for, when they showed.
 * @property source the app, and in a browser the website, the bubble's pictures were taken in.
 */
class RecordedProfile(
    val lines: List<ProfileLine>,
    val personId: String? = null,
    val username: String? = null,
    val platform: String? = null,
    val source: ChatSource? = null,
) {
    override fun toString(): String = "RecordedProfile(${lines.size} lines)"
}

/** Carries a profile from a screen recording to the reply screen (owner request, 2026-12-27). */
class ProfileHandoff(
    timeToLiveMillis: Long = ConversationHandoff.DEFAULT_TIME_TO_LIVE_MILLIS,
    clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : Handoff<RecordedProfile>(timeToLiveMillis, clock)
