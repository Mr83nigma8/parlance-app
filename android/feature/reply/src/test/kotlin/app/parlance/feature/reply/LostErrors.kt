package app.parlance.feature.reply

import java.io.File
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * An error inside a view model's coroutine would vanish in these tests, leaving only a screen that never
 * changes. This writes it down, and CI prints it. Found through META-INF/services.
 */
class LostErrors : AbstractCoroutineContextElement(CoroutineExceptionHandler), CoroutineExceptionHandler {
    override fun handleException(context: CoroutineContext, exception: Throwable) {
        File("build").mkdirs()
        File("build/lost-errors.txt").appendText("${Thread.currentThread().name}: ${exception.stackTraceToString().take(4_000)}\n")
    }
}
