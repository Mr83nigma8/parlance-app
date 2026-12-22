package app.parlance.core.stitch

/** Who sent a message, as far as one reading could tell. */
enum class StitchSender { ME, THEM, UNKNOWN }

/** Which way the owner scrolled while recording. */
enum class ScrollDirection {
    /** Towards newer messages: later batches are newer. */
    DOWN,

    /** Towards older messages: later batches are older. */
    UP,
}

/** Where [StitchResult.direction] came from. */
enum class DirectionSource {
    /** The batches' overlaps showed it. */
    OVERLAP,

    /** The caller said so. */
    OVERRIDE,

    /** Nothing showed it, so [ScrollDirection.DOWN] was assumed. */
    ASSUMED,
}

/**
 * One message as read from one screen. [toString] leaves the text and time out.
 *
 * @property timeLabel the time shown with it, exactly as the app wrote it, if any.
 * @property cutTop its beginning was off the top of the screen.
 * @property cutBottom its end was off the bottom of the screen.
 */
class ReadMessage(
    val sender: StitchSender,
    val text: String,
    val timeLabel: String? = null,
    val cutTop: Boolean = false,
    val cutBottom: Boolean = false,
) {
    override fun toString(): String =
        "ReadMessage($sender, ${text.length} characters, time=${timeLabel != null}, cutTop=$cutTop, cutBottom=$cutBottom)"
}

/** The messages of one batch, from the top of the screen to the bottom. */
class ReadBatch(val messages: List<ReadMessage>) {
    override fun toString(): String = "ReadBatch(${messages.size} messages)"
}

/**
 * One message of the joined conversation. [toString] leaves the text and time out.
 *
 * @property cutTop its beginning was never read, in any batch.
 * @property cutBottom its end was never read, in any batch.
 * @property senderConflict one reading said ME and another THEM, so [sender] is UNKNOWN.
 * @property readings how many times it was read.
 */
class StitchedMessage(
    val sender: StitchSender,
    val text: String,
    val timeLabel: String?,
    val cutTop: Boolean,
    val cutBottom: Boolean,
    val senderConflict: Boolean,
    val readings: Int,
) {
    override fun toString(): String =
        "StitchedMessage($sender, ${text.length} characters, time=${timeLabel != null}, cutTop=$cutTop, " +
            "cutBottom=$cutBottom, conflict=$senderConflict, readings=$readings)"
}

/**
 * The joined conversation, oldest first. [toString] shows only counts.
 *
 * @property gaps indexes into [messages]. Something may be missing, or repeated, between the message
 *   at each index and the one before it, because no overlap could be proved there.
 * @property mergedMessages how many repeated readings were folded into another one.
 */
class StitchResult(
    val messages: List<StitchedMessage>,
    val gaps: List<Int>,
    val mergedMessages: Int,
    val direction: ScrollDirection,
    val directionSource: DirectionSource,
) {
    /** Indexes into [messages] of those whose sender the readings disagreed about. */
    val conflicts: List<Int> = messages.indices.filter { messages[it].senderConflict }

    override fun toString(): String =
        "StitchResult(${messages.size} messages, ${gaps.size} gaps, ${conflicts.size} conflicts, " +
            "$mergedMessages merged, $direction, $directionSource)"
}
