package app.parlance.feature.assist

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.lang.ref.WeakReference

/**
 * Parlance Assist's screen reader, ported from the prototype (`prototypes/assist-capture`). It asks
 * Android for no events at all (res/xml/assist_accessibility_service.xml), so nothing reaches it in
 * the background: it reads the screen only when the bubble is tapped, through [readFocusedChat]. It
 * never logs or stores what it reads.
 */
class AssistAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = WeakReference(this)
        // Bring the bubble back whenever Android (re)starts the service, unless the owner turned it off.
        BubbleController.showIfWanted(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (connected?.get() === this) connected = null
    }

    /**
     * Reads the focused app window (never Parlance's own windows) and returns its package name with
     * what was found, or null if no other app's window is on screen. Call it off the main thread:
     * each node is fetched from the other app.
     */
    fun readFocusedChat(rtl: Boolean): Pair<String?, Extraction>? {
        // Start from fresh nodes: the service gets no events, so a cached tree could be stale.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) clearCache()
        val root = focusedAppRoot() ?: return null
        val snapshot = NodeSnapshot.of(root)
        return root.packageName?.toString() to ChatExtractor.extract(snapshot, rtl)
    }

    private fun focusedAppRoot(): AccessibilityNodeInfo? {
        val apps = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { window -> window.root?.takeIf { !isOwn(it) }?.let { window to it } }
        // In split screen there are two app windows: the focused one is the one in use.
        val chosen = apps.firstOrNull { it.first.isFocused }
            ?: apps.firstOrNull { it.first.isActive }
            ?: apps.maxByOrNull { (window, _) ->
                val bounds = Rect()
                window.getBoundsInScreen(bounds)
                bounds.width().toLong() * bounds.height()
            }
        return chosen?.second ?: rootInActiveWindow?.takeIf { !isOwn(it) }
    }

    private fun isOwn(node: AccessibilityNodeInfo): Boolean = node.packageName?.toString() == packageName

    companion object {
        @Volatile
        private var connected: WeakReference<AssistAccessibilityService>? = null

        /** The running service, or null if screen reading is turned off. */
        val current: AssistAccessibilityService? get() = connected?.get()
    }
}
