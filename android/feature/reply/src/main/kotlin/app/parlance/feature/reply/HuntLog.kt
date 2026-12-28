package app.parlance.feature.reply

import java.util.concurrent.ConcurrentLinkedQueue

/** Temporary: what happened, in order, with the real time and the thread. */
internal object HuntLog {
    private val lines = ConcurrentLinkedQueue<String>()
    private var from = System.nanoTime()

    fun start() {
        lines.clear()
        from = System.nanoTime()
    }

    fun add(what: String) {
        lines += "${(System.nanoTime() - from) / 100_000 / 10.0}ms ${Thread.currentThread().name.take(24)} $what"
    }

    fun all(): List<String> = lines.toList()
}
