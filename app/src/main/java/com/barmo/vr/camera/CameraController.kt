package com.barmo.vr.camera

import android.content.Context
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.barmo.vr.core.PerformanceMode
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Rear-camera passthrough via CameraX. The caller supplies the SurfaceProvider
 * (PreviewView in 2D mode, an OpenGL SurfaceTexture in VR mode) and an optional
 * ImageAnalysis analyzer (hand tracking).
 */
class CameraController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val listener: Listener,
) {
    enum class State { STARTING, STREAMING, ERROR }

    interface Listener {
        fun onCameraState(state: State, message: String)
    }

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var modeName = ""

    fun start(
        mode: PerformanceMode,
        surfaceProvider: Preview.SurfaceProvider,
        analyzer: ImageAnalysis.Analyzer?,
        targetRotation: Int,
    ) {
        modeName = mode.name.lowercase()
        listener.onCameraState(State.STARTING, "Opening rear camera…")
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val selector = CameraSelector.DEFAULT_BACK_CAMERA
                if (!p.hasCamera(selector)) {
                    listener.onCameraState(State.ERROR, "No rear camera found on this device.")
                    return@addListener
                }

                val previewRes = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(mode.cameraSize, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                    ).build()
                val preview = Preview.Builder()
                    .setResolutionSelector(previewRes)
                    .setTargetRotation(targetRotation)
                    .build()
                preview.setSurfaceProvider(surfaceProvider)

                val useCases = mutableListOf<UseCase>(preview)
                if (analyzer != null) {
                    val analysisRes = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(mode.analysisSize, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                        ).build()
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(analysisRes)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setTargetRotation(targetRotation)
                        .build()
                    analysis.setAnalyzer(analysisExecutor, analyzer)
                    useCases += analysis
                }

                p.unbindAll()
                val cam = p.bindToLifecycle(lifecycleOwner, selector, *useCases.toTypedArray())
                camera = cam
                cam.cameraInfo.cameraState.removeObservers(lifecycleOwner)
                cam.cameraInfo.cameraState.observe(lifecycleOwner) { s ->
                    s.error?.let { listener.onCameraState(State.ERROR, "Camera error (code ${it.code}).") }
                }
            } catch (e: Exception) {
                listener.onCameraState(State.ERROR, "Camera failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Called by whoever owns the surface when the first frame is really visible. */
    fun reportStreaming() {
        listener.onCameraState(State.STREAMING, "Camera live ($modeName)")
    }

    fun stop() {
        provider?.unbindAll()
        camera = null
    }

    fun release() {
        stop()
        analysisExecutor.shutdown()
    }
}
