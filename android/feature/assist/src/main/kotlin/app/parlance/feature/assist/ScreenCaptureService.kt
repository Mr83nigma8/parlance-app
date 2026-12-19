package app.parlance.feature.assist

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import java.nio.ByteBuffer

/**
 * The screenshot backup, following Android 14 to 17's rules: it runs as a foreground service
 * of type mediaProjection, started only after the person agreed in Android's own dialog; it
 * registers its callback before creating the capture display; it captures one frame, stops
 * sharing at once, reads the text on the phone with ML Kit, and discards the picture. Ported from
 * the prototype (`prototypes/assist-capture`).
 */
class ScreenCaptureService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val takeFrameRunnable = Runnable { takeFrame() }
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var latest: Image? = null
    private var startedAt = 0L
    private var densityDpi = 0
    private var barHeights = 0 to 0
    private var frameTaken = false
    private var done = false

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            // Sharing stopped (by the person or by Android) before a picture was taken.
            if (!frameTaken) complete(null)
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            // Android 14+: match the shared app's size, so its text isn't shrunk.
            resizeTo(width, height)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires this foreground service to run before getMediaProjection().
        goForeground()
        if (projection != null || done) return START_NOT_STICKY
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val consent = intent?.let { consentOf(it) }
        if (resultCode != Activity.RESULT_OK || consent == null) {
            complete(null)
            return START_NOT_STICKY
        }
        try {
            begin(resultCode, consent)
        } catch (e: RuntimeException) {
            complete(null)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopProjection()
        BubbleController.setHiddenForCapture(false)
        super.onDestroy()
    }

    private fun goForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.assist_capture_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.assist_ic_notification)
            .setContentTitle(getString(R.string.assist_capture_notification))
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    private fun consentOf(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_CONSENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_CONSENT)
        }

    private fun begin(resultCode: Int, consent: Intent) {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val mediaProjection = manager.getMediaProjection(resultCode, consent)
            ?: throw IllegalStateException("No projection")
        projection = mediaProjection
        // Android 14+ requires the callback before the capture display is created.
        mediaProjection.registerCallback(callback, main)
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        densityDpi = metrics.densityDpi
        barHeights = if (Settings.canDrawOverlays(this)) {
            ScreenAreas.systemBarHeights(ScreenAreas.overlayContext(this))
        } else {
            0 to 0
        }
        val imageReader = newReader(metrics.widthPixels, metrics.heightPixels)
        reader = imageReader
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "ParlanceAssistCapture",
            metrics.widthPixels,
            metrics.heightPixels,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface,
            null,
            main,
        )
        startedAt = SystemClock.uptimeMillis()
        // Give the closing panel and the consent dialog time to leave the screen.
        main.postDelayed(takeFrameRunnable, SETTLE_MILLIS)
    }

    @SuppressLint("WrongConstant") // Screen capture uses PixelFormat.RGBA_8888, as Android's docs show.
    private fun newReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).apply {
            setOnImageAvailableListener({ source -> onFrame(source) }, main)
        }

    /** Keeps only the newest frame; older ones are closed straight away. */
    private fun onFrame(source: ImageReader) {
        val image = try {
            source.acquireLatestImage()
        } catch (e: IllegalStateException) {
            null
        } ?: return
        if (frameTaken || source !== reader) {
            image.close()
            return
        }
        latest?.close()
        latest = image
    }

    private fun resizeTo(width: Int, height: Int) {
        if (frameTaken || width <= 0 || height <= 0) return
        val display = virtualDisplay ?: return
        val old = reader
        val fresh = newReader(width, height)
        reader = fresh
        latest?.close()
        latest = null
        display.surface = fresh.surface
        display.resize(width, height, densityDpi)
        old?.close()
    }

    private fun takeFrame() {
        if (frameTaken || done) return
        val image = latest
        if (image == null) {
            if (SystemClock.uptimeMillis() - startedAt < MAX_WAIT_MILLIS) {
                main.postDelayed(takeFrameRunnable, RETRY_MILLIS)
            } else {
                complete(null)
            }
            return
        }
        latest = null
        frameTaken = true
        val bitmap = try {
            ImageFrames.toBitmap(image)
        } catch (e: RuntimeException) {
            null
        } finally {
            image.close()
        }
        // One frame is all it needs: stop sharing the screen straight away.
        stopProjection()
        BubbleController.setHiddenForCapture(false)
        if (bitmap == null) {
            complete(null)
            return
        }
        // Cut down to the chat area remembered for the app read last (issue #61), so only the
        // conversation is read. The bars are outside it.
        val crop = try {
            AssistReader.screenshotCrop(this, bitmap.width, bitmap.height)
        } catch (e: RuntimeException) {
            null
        }
        val shot = crop?.let { cropTo(bitmap, it) } ?: bitmap
        val picture = Box(0, 0, shot.width, shot.height)
        val (topBar, bottomBar) = if (shot !== bitmap) 0 to 0 else barHeights
        val rtl = Locales.isRtl()
        OcrReader.read(shot) { blocks, _ ->
            shot.recycle() // The picture is discarded as soon as its text is read.
            complete(blocks?.let { ScreenshotLines.toChatLines(it, picture, topBar, bottomBar, rtl) })
        }
    }

    /** [bitmap] cut to [crop], and the full picture discarded; null (keeping [bitmap]) if it can't be cut. */
    private fun cropTo(bitmap: Bitmap, crop: Box): Bitmap? {
        val cut = try {
            Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (cut !== bitmap) bitmap.recycle()
        return cut
    }

    private fun stopProjection() {
        main.removeCallbacks(takeFrameRunnable)
        latest?.close()
        latest = null
        virtualDisplay?.release()
        virtualDisplay = null
        projection?.let {
            it.unregisterCallback(callback)
            it.stop()
        }
        projection = null
        reader?.close()
        reader = null
    }

    /** Hands what was read ([lines], or null if nothing could be read) on, once, and stops. */
    private fun complete(lines: List<ChatLine>?) {
        if (done) return
        done = true
        stopProjection()
        BubbleController.setHiddenForCapture(false)
        AssistReader.screenshotRead(this, lines)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "assist_capture"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_CONSENT = "consent"
        private const val SETTLE_MILLIS = 700L
        private const val RETRY_MILLIS = 150L
        private const val MAX_WAIT_MILLIS = 3_000L

        fun startIntent(context: Context, resultCode: Int, consent: Intent): Intent =
            Intent(context, ScreenCaptureService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_CONSENT, consent)
    }
}

/** Copies a captured RGBA frame into a bitmap, row by row (rows can carry padding). */
object ImageFrames {
    fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        check(pixelStride == 4) { "Unexpected pixel layout" }
        val rowBytes = image.width * pixelStride
        val source = plane.buffer
        val packed = ByteBuffer.allocate(rowBytes * image.height)
        val row = ByteArray(rowBytes)
        for (y in 0 until image.height) {
            source.position(y * plane.rowStride)
            source.get(row, 0, rowBytes)
            packed.put(row)
        }
        packed.rewind()
        val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(packed)
        return bitmap
    }
}
