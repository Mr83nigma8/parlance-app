package app.parlance.prototype.assist

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.TextView

/** Plain-language setup: turn on screen reading (with the restricted-settings step), allow the bubble. */
class SetupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        SystemBars.pad(findViewById(R.id.root))
        findViewById<Button>(R.id.open_accessibility).setOnClickListener {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.open_app_info).setOnClickListener {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        findViewById<Button>(R.id.allow_bubble).setOnClickListener {
            startActivity(Intent(this, BubblePermissionActivity::class.java))
        }
        findViewById<Button>(R.id.toggle_bubble).setOnClickListener {
            if (BubbleController.isShowing) BubbleController.hideByUser(this) else BubbleController.show(this)
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        findViewById<TextView>(R.id.reader_status).setText(if (isReaderOn()) R.string.reader_on else R.string.reader_off)
        val allowed = Settings.canDrawOverlays(this)
        findViewById<TextView>(R.id.bubble_status).setText(
            when {
                BubbleController.isShowing -> R.string.bubble_showing
                allowed -> R.string.bubble_allowed
                else -> R.string.bubble_not_allowed
            },
        )
        findViewById<View>(R.id.allow_bubble).visibility = if (allowed) View.GONE else View.VISIBLE
        val toggle = findViewById<Button>(R.id.toggle_bubble)
        toggle.visibility = if (allowed) View.VISIBLE else View.GONE
        toggle.setText(if (BubbleController.isShowing) R.string.hide_bubble else R.string.show_bubble)
    }

    private fun isReaderOn(): Boolean =
        getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.id.startsWith("$packageName/") }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
