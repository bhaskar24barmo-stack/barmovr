package com.barmo.vr.tracking

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.barmo.vr.core.PerformanceMode
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker

/**
 * MediaPipe Hand Landmarker fed from CameraX ImageAnalysis frames.
 * If the model file is missing, [ready] stays false and the app uses touch/gaze instead.
 */
class HandTracker(
    private val context: Context,
    private val onHands: (List<List<NormalizedLandmark>>) -> Unit,
) : ImageAnalysis.Analyzer {

    @Volatile var ready = false
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var intervalMs = PerformanceMode.STANDARD.handIntervalMs
    @Volatile var thermalMultiplier = 1f
    @Volatile var lastImageW = 640
        private set
    @Volatile var lastImageH = 480
        private set
    @Volatile var lastLatencyMs = 0L
        private set

    private var landmarker: HandLandmarker? = null
    private var lastSubmit = 0L
    private var lastTimestamp = 0L
    @Volatile private var submitWallMs = 0L

    /** Blocking; call off the main thread. */
    fun init(): Boolean {
        return try {
            val base = BaseOptions.builder().setModelAssetPath(MODEL).build()
            val opts = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.5f)
                .setMinHandPresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setResultListener { result, _ ->
                    val wall = submitWallMs
                    if (wall > 0L) lastLatencyMs = SystemClock.uptimeMillis() - wall
                    onHands(result.landmarks())
                }
                .setErrorListener { e -> error = e.message }
                .build()
            landmarker = HandLandmarker.createFromOptions(context, opts)
            ready = true
            true
        } catch (e: Exception) {
            error = "Hand model unavailable (${e.message?.take(80)}). Using touch/gaze controls."
            ready = false
            false
        }
    }

    fun setMode(mode: PerformanceMode) {
        intervalMs = mode.handIntervalMs
    }

    override fun analyze(image: ImageProxy) {
        val lm = landmarker
        val now = SystemClock.uptimeMillis()
        val effectiveInterval = (intervalMs * thermalMultiplier).toLong()
        if (lm == null || now - lastSubmit < effectiveInterval) {
            image.close()
            return
        }
        lastSubmit = now
        try {
            val raw = image.toBitmap()
            val rot = image.imageInfo.rotationDegrees
            val bmp = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { raw.recycle() }
            } else raw
            lastImageW = bmp.width
            lastImageH = bmp.height
            val ts = maxOf(now, lastTimestamp + 1)
            lastTimestamp = ts
            submitWallMs = now
            lm.detectAsync(BitmapImageBuilder(bmp).build(), ts)
        } catch (e: Exception) {
            error = e.message
        } finally {
            image.close()
        }
    }

    fun release() {
        ready = false
        try { landmarker?.close() } catch (_: Exception) {}
        landmarker = null
    }

    companion object {
        const val MODEL = "hand_landmarker.task"
    }
}
