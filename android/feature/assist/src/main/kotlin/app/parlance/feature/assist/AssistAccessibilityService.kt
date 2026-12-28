package app.parlance.feature.assist

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.parlance.core.common.ChatSource
import java.lang.ref.WeakReference

/**
 * Parlance Assist's screen reader, ported from the prototype (`prototypes/assist-capture`). It asks
 * Android for no events at all (res/xml/assist_accessibility_service.xml), so nothing reaches it in
 * the background: it reads the screen only when the bubble is tapped, through [readFocusedScreen], and
 * [AccessibilityCamera] takes pictures only from one tap to the next. It never logs or stores what it
 * reads.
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
        BubblePictures.cancel()
        if (connected?.get() === this) connected = null
    }

    /**
     * Reads the focused app window (never Parlance's own windows): which app it is, in a web browser
     * which website (issue #61), and a copy of its accessibility tree. Null if no other app's window
     * is on screen. Call it off the main thread: each node is fetched from the other app.
     */
    fun readFocusedScreen(): ScreenRead? {
        // Start from fresh nodes: the service gets no events, so a cached tree could be stale.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) clearCache()
        val root = focusedAppRoot() ?: return null
        return ScreenRead(sourceOf(root), NodeSnapshot.of(root))
    }

    private fun sourceOf(root: AccessibilityNodeInfo): ChatSource {
        val app = root.packageName?.toString().orEmpty()
        val site = if (BrowserSites.isBrowser(app)) siteIn(root, app) else null
        return ChatSource(app, site, appName(app))
    }

    /** The window of the app in use, for pictures of it, and which app (and website) it is. Off the main thread. */
    internal fun appInFront(): Pair<AppWindow, ChatSource>? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) clearCache()
        val root = focusedAppRoot() ?: return null
        val source = sourceOf(root)
        val bounds = Rect().also(root::getBoundsInScreen)
        return AppWindow(root.windowId, source.app, bounds.toBox(), inFront = true) to source
    }

    /**
     * Where [known]'s app is now: the window he's using when that's another one of the same app, such as a
     * photo he opened, or else [known] itself. Null when it's no longer on screen. Off the main thread.
     */
    internal fun windowNow(known: AppWindow): AppWindow? {
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val used = apps.firstOrNull { it.isFocused } ?: apps.firstOrNull { it.isActive }
        val window = used?.takeIf { it.id == known.id || it.root?.packageName?.toString() == known.app }
            ?: apps.firstOrNull { it.id == known.id }
            ?: return null
        val bounds = Rect().also(window::getBoundsInScreen)
        return AppWindow(window.id, known.app, bounds.toBox(), inFront = window == used)
    }

    private fun Rect.toBox() = Box(left, top, right, bottom)

    /**
     * The website open in browser [app]: the domain in its address bar, read only while nobody is
     * typing in it and cut down to the domain at once (see [BrowserSites.siteOf]); or, when the bar
     * has scrolled away, the website last seen there. The address bar is the one box Parlance Assist
     * looks into, and only for this.
     */
    private fun siteIn(root: AccessibilityNodeInfo, app: String): String? {
        for (id in BrowserSites.addressBarIds(app)) {
            val bars = try {
                root.findAccessibilityNodeInfosByViewId(id)
            } catch (e: RuntimeException) {
                emptyList()
            }
            for (bar in bars) {
                if (bar.isPassword || bar.isFocused) continue
                val site = bar.text?.let { BrowserSites.siteOf(it.toString()) } ?: continue
                BrowserSites.remember(app, site)
                return site
            }
        }
        return BrowserSites.lastSite(app)
    }

    /** The app's name as the phone shows it, such as a dating app's name, or null if Android won't say. */
    private fun appName(app: String): String? {
        if (app.isEmpty()) return null
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(app, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(app, 0)
            }
            packageManager.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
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

/** What was on screen when the bubble was tapped: the app (and website) and a copy of its tree. In memory only. */
class ScreenRead(val source: ChatSource, val root: ScreenNode) {
    override fun toString(): String = "ScreenRead($source)"
}
