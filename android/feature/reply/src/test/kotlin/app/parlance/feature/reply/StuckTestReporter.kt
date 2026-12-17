package app.parlance.feature.reply

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * TEMPORARY DIAGNOSTIC (issue #28): while a test runs much longer than it should, prints the test
 * thread's stack to standard error, so the CI log shows where it is stuck. Removed after the fix.
 */
internal class StuckTestReporter : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val testThread = Thread.currentThread()
            val done = AtomicBoolean(false)
            val watcher = thread(isDaemon = true, name = "stuck-test-reporter") {
                var waited = 0L
                for (pause in longArrayOf(20, 20, 40)) {
                    try {
                        Thread.sleep(pause * 1000)
                    } catch (_: InterruptedException) {
                        return@thread
                    }
                    waited += pause
                    if (done.get()) return@thread
                    val stack = testThread.stackTrace
                    System.err.print(
                        buildString {
                            appendLine("=== STUCK ${description.methodName} after ${waited}s, ${stack.size} frames ===")
                            stack.take(160).forEach { appendLine("    at $it") }
                        },
                    )
                }
            }
            try {
                base.evaluate()
            } finally {
                done.set(true)
                watcher.interrupt()
            }
        }
    }
}
