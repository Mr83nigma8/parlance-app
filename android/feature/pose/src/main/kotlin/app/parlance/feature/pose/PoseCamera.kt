package app.parlance.feature.pose

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.*
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.parlance.core.pose.*
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Borrow one frame until return. Implementations must be offline and must not retain the proxy. */
internal fun interface LandmarkFinder {
    fun find(frame: ImageProxy, camera: CameraFacing): PoseFrame?
}

internal class FrameCoach(
    private val finder: LandmarkFinder,
    private val facing: CameraFacing,
    private val report: (PoseGuidance?) -> Unit,
) : ImageAnalysis.Analyzer {
    private val engine = PoseCoachEngine()

    override fun analyze(image: ImageProxy) {
        val guidance = try {
            finder.find(image, facing)?.let(engine::processFrame)
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        } finally {
            image.close()
        }
        if (guidance == null) engine.reset()
        report(guidance)
    }
}

/** CameraX's memory callback never creates a file. Scale large burst images independently. */
internal suspend fun LifecycleCameraController.shot(worker: java.util.concurrent.Executor): Bitmap =
    suspendCancellableCoroutine { result ->
        takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    if (!result.isActive) return
                    val photo = image.toBitmap()
                    val scale = minOf(1f, 3072f / maxOf(photo.width, photo.height))
                    val matrix = Matrix().apply {
                        setScale(scale, scale)
                        postRotate(image.imageInfo.rotationDegrees.toFloat())
                    }
                    val output = Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, matrix, true)
                    if (output !== photo) photo.recycle()
                    result.resume(output)
                } catch (failed: Exception) {
                    result.resumeWithException(failed)
                } catch (memory: OutOfMemoryError) {
                    result.resumeWithException(memory)
                } catch (error: LinkageError) {
                    result.resumeWithException(error)
                } finally {
                    image.close()
                }
            }
            override fun onError(exception: ImageCaptureException) {
                result.resumeWithException(exception)
            }
        })
    }

@Composable
internal fun LiveCamera(
    model: PoseViewModel,
    finder: LandmarkFinder?,
    onReady: ((suspend () -> Bitmap)?) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val preview = remember(context) { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    // The picture is larger than its place, to fill it, and would lie over the title and the buttons.
    AndroidView(factory = { preview }, modifier = modifier.clipToBounds())
    val front = model.front
    DisposableEffect(owner, model.binding, finder) {
        val worker = Executors.newSingleThreadExecutor()
        var camera: LifecycleCameraController? = null
        var attached = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) model.stop()
        }
        owner.lifecycle.addObserver(observer)
        fun failed() {
            onReady(null)
            model.notice = R.string.pose_failed
        }
        try {
            val controller = LifecycleCameraController(context)
            camera = controller
            controller.cameraSelector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val analysis = if (finder == null) 0 else CameraController.IMAGE_ANALYSIS
            controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE or analysis)
            val shutter: suspend () -> Bitmap = { controller.shot(worker) }
            if (finder != null) {
                val facing = if (front) CameraFacing.FRONT else CameraFacing.BACK
                controller.setImageAnalysisAnalyzer(worker, FrameCoach(finder, facing) { result ->
                    context.mainExecutor.execute {
                        if (attached && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            model.instruction = result?.instructions?.firstOrNull()?.type
                            if (result?.isReady == true && model.automatic) model.start(shutter)
                        }
                    }
                })
            }
            preview.controller = controller
            controller.bindToLifecycle(owner)
            val ready = controller.initializationFuture
            ready.addListener({
                if (attached) {
                    try {
                        ready.get()
                        if (controller.hasCamera(controller.cameraSelector)) onReady(shutter) else failed()
                    } catch (_: Exception) { failed() }
                }
            }, context.mainExecutor)
        } catch (_: Exception) {
            failed()
        } catch (_: LinkageError) {
            failed()
        }
        onDispose {
            attached = false
            owner.lifecycle.removeObserver(observer)
            model.stop()
            onReady(null)
            preview.controller = null
            camera?.unbind()
            worker.shutdown()
        }
    }
}
