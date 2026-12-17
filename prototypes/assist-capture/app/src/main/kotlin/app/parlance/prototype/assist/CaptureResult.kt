package app.parlance.prototype.assist

import java.util.concurrent.atomic.AtomicLong

enum class ReadMethod { ACCESSIBILITY, SCREENSHOT, SHARED_TEXT, SHARED_IMAGE }

enum class ReadStatus {
    OK,

    /** The accessibility service isn't turned on. */
    SCREEN_READER_OFF,

    /** No other app's window was found to read. */
    NO_WINDOW,
    FAILED,
}

/** One reading of the screen (or of something shared). Lives in memory only. */
class CaptureResult(
    val id: Long,
    val method: ReadMethod,
    val lines: List<ChatLine>,
    val status: ReadStatus = ReadStatus.OK,
    /** The package of the app that was read, such as com.whatsapp. */
    val sourcePackage: String? = null,
    val elapsedMillis: Long = 0,
    /** Why it failed: an exception's class name, never any text that was read. */
    val problem: String? = null,
) {
    val messages: List<ChatLine> get() = lines.filter { it.kind == LineKind.MESSAGE }

    fun withSender(index: Int, sender: Sender): CaptureResult {
        val changed = lines.mapIndexed { i, line -> if (i == index) line.withSender(sender) else line }
        return CaptureResult(id, method, changed, status, sourcePackage, elapsedMillis, problem)
    }

    override fun toString(): String = "CaptureResult(id=$id, method=$method, status=$status, lines=${lines.size})"
}

/**
 * Holds the latest reading in memory, and nowhere else: never on disk, in saved state or in
 * logs. Readings are matched by id, so a closing panel can't forget a newer reading.
 */
object ResultHolder {
    private val ids = AtomicLong()

    @Volatile
    private var current: CaptureResult? = null

    fun newId(): Long = ids.incrementAndGet()

    fun publish(result: CaptureResult) {
        current = result
    }

    fun get(id: Long): CaptureResult? = current?.takeIf { it.id == id }

    fun update(id: Long, change: (CaptureResult) -> CaptureResult) {
        val result = current
        if (result != null && result.id == id) current = change(result)
    }

    fun forget(id: Long) {
        if (current?.id == id) current = null
    }
}
