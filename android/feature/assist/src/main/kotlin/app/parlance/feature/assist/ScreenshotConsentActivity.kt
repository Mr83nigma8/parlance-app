package app.parlance.feature.assist

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/**
 * An invisible screen that asks Android's own screen-sharing question, every time: Android
 * 14+ requires fresh consent for each capture and lets the person share one app or the whole
 * screen. With consent, it starts [ScreenCaptureService] and gets out of the way. It runs in its own
 * task (see the manifest), so Parlance's other screens never come forward into the picture.
 */
class ScreenshotConsentActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // The question is already on screen.
        val manager = getSystemService(MediaProjectionManager::class.java)
        val consent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
        } else {
            manager.createScreenCaptureIntent()
        }
        startActivityForResult(consent, REQUEST_CONSENT)
    }

    // The platform result API keeps this invisible screen a plain Activity.
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CONSENT) return
        if (resultCode == RESULT_OK && data != null) {
            BubbleController.setHiddenForCapture(true)
            startForegroundService(ScreenCaptureService.startIntent(this, resultCode, data))
        } else {
            Toast.makeText(this, R.string.assist_screenshot_cancelled, Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private companion object {
        const val REQUEST_CONSENT = 1
    }
}
