package app.parlance.prototype.assist

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button

/**
 * Explains the "Appear on top" permission in plain words before Android's own screen asks
 * for it. Once it's allowed, the bubble appears and this screen closes.
 */
class BubblePermissionActivity : Activity() {

    private var sentToSettings = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bubble_permission)
        SystemBars.pad(findViewById(R.id.root))
        sentToSettings = savedInstanceState?.getBoolean(KEY_SENT) ?: false
        findViewById<Button>(R.id.continue_to_settings).setOnClickListener {
            sentToSettings = true
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
            } catch (e: ActivityNotFoundException) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            }
        }
        findViewById<Button>(R.id.not_now).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        if (sentToSettings && Settings.canDrawOverlays(this)) {
            BubbleController.show(this)
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SENT, sentToSettings)
    }

    private companion object {
        const val KEY_SENT = "sent_to_settings"
    }
}
