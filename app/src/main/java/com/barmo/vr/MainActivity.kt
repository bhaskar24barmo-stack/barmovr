package com.barmo.vr

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.barmo.vr.camera.CameraController
import com.barmo.vr.core.AppServices
import com.barmo.vr.core.DeviceCapabilities
import com.barmo.vr.core.PerformanceMode
import com.barmo.vr.gestures.CursorState
import com.barmo.vr.gestures.GestureEngine
import com.barmo.vr.gestures.InteractionController
import com.barmo.vr.rendering.VrRenderer
import com.barmo.vr.screen.ScreenCaptureService
import com.barmo.vr.settings.BarmoSettings
import com.barmo.vr.tracking.HandTracker
import com.barmo.vr.tracking.HeadTracker
import com.barmo.vr.windows.HostActions
import com.barmo.vr.windows.WindowManagerVR
import com.barmo.vr.windows.WindowType

/**
 * Single-activity BARMO VR shell.
 * 2D mode: camera passthrough with draggable windows. VR mode: OpenGL ES stereo (left/right eye).
 */
class MainActivity : AppCompatActivity(), CameraController.Listener, HostActions, GestureEngine.Listener {

    private lateinit var services: AppServices
    private lateinit var settings: BarmoSettings
    private lateinit var previewView: PreviewView
    private lateinit var glView: GLSurfaceView
    private lateinit var host: FrameLayout
    private lateinit var touchLayer: View
    private lateinit var cursorView: View
    private lateinit var hud: TextView
    private lateinit var permissionPanel: View
    private lateinit var permissionMessage: TextView
    private lateinit var permissionButton: Button

    private lateinit var camera: CameraController
    private lateinit var wm: WindowManagerVR
    private lateinit var head: HeadTracker
    private lateinit var hand: HandTracker
    private lateinit var gestures: GestureEngine
    private lateinit var interaction: InteractionController
    private lateinit var renderer: VrRenderer

    private val handler = Handler(Looper.getMainLooper())
    private var panelAction: () -> Unit = {}
    private var handInitDone = false
    private var resumed = false

    private val perf: PerformanceMode get() = if (settings.lowPerformance) PerformanceMode.LOW else PerformanceMode.STANDARD

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) ensureCameraAndStart() else showPermissionDenied()
        }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val data = r.data
            if (r.resultCode == Activity.RESULT_OK && data != null) {
                val i = Intent(this, ScreenCaptureService::class.java)
                    .putExtra(ScreenCaptureService.EXTRA_CODE, r.resultCode)
                    .putExtra(ScreenCaptureService.EXTRA_DATA, data)
                ContextCompat.startForegroundService(this, i)
                wm.open(WindowType.SCREEN)
            } else {
                hud.text = "Screen capture was not allowed"
            }
        }

    private val ticker = object : Runnable {
        override fun run() {
            interaction.tick()
            handler.postDelayed(this, 33)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        services = AppServices(this)
        settings = services.settings
        previewView = findViewById(R.id.previewView)
        glView = findViewById(R.id.glView)
        host = findViewById(R.id.windowHost)
        touchLayer = findViewById(R.id.vrTouchLayer)
        cursorView = findViewById(R.id.cursorView)
        hud = findViewById(R.id.hud)
        permissionPanel = findViewById(R.id.permissionPanel)
        permissionMessage = findViewById(R.id.permissionMessage)
        permissionButton = findViewById(R.id.permissionButton)
        permissionButton.setOnClickListener { panelAction() }

        previewView.implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        previewView.scaleType = PreviewView.ScaleType.FILL_CENTER

        head = HeadTracker(this)
        camera = CameraController(this, this, this)
        wm = WindowManagerVR(this, host, services, this)
        val cursor = CursorState()
        interaction = InteractionController(host, wm, head, settings, cursor, cursorView)
        gestures = GestureEngine(this)
        hand = HandTracker(this) { lm ->
            handler.post { if (lm == null) gestures.lost() else gestures.process(lm) }
        }

        renderer = VrRenderer(
            this, wm, head, settings, cursor,
            onSurface = { if (resumed && settings.vrMode) startCamera() },
            onFirstFrame = { camera.reportStreaming() },
        )
        glView.setEGLContextClientVersion(2)
        glView.setRenderer(renderer)
        glView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        glView.preserveEGLContextOnPause = false

        touchLayer.setOnTouchListener { _, ev -> interaction.onTouch(ev, touchLayer.width); true }
        previewView.previewStreamState.observe(this) { s ->
            if (!settings.vrMode && s == PreviewView.StreamState.STREAMING) camera.reportStreaming()
        }

        wm.open(WindowType.DOCK)
        applyModeViews()
        enterImmersive()
        ensureCameraAndStart()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        glView.onResume()
        head.start()
        wm.resumeAll()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        enterImmersive()
        if (!settings.vrMode && handInitDone && hasCameraPermission()) startCamera()
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(ticker)
        camera.stop()               // avoids CameraX re-opening a dead GL surface after resume
        renderer.invalidateProvider()
        glView.onPause()
        head.stop()
        wm.pauseAll()
        super.onPause()
    }

    override fun onDestroy() {
        wm.destroy()
        hand.release()
        camera.release()
        ScreenCaptureService.stop(this)
        services.shutdown()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    // ---- camera / permissions ------------------------------------------------------------------

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun ensureCameraAndStart() {
        if (!hasCameraPermission()) { showPermissionRationale(); return }
        permissionPanel.visibility = View.GONE
        if (handInitDone) { startCamera(); return }
        hud.text = "Loading hand tracking…"
        services.io.execute {
            val ok = hand.init()
            services.main.post {
                handInitDone = true
                if (!ok) hud.text = hand.error ?: "Hand tracking unavailable"
                startCamera()
            }
        }
    }

    private fun displayRotation(): Int {
        @Suppress("DEPRECATION")
        return windowManager.defaultDisplay.rotation
    }

    private fun startCamera() {
        if (!hasCameraPermission() || !handInitDone) return
        permissionPanel.visibility = View.GONE
        hand.setMode(perf)
        val analyzer = if (settings.handTracking && hand.ready) hand else null
        val provider = if (settings.vrMode) renderer.surfaceProvider ?: return else previewView.surfaceProvider
        camera.start(perf, provider, analyzer, displayRotation())
    }

    private fun showPermissionRationale() {
        permissionMessage.setText(R.string.permission_needed)
        permissionButton.setText(R.string.grant_permission)
        panelAction = { permissionLauncher.launch(Manifest.permission.CAMERA) }
        permissionPanel.visibility = View.VISIBLE
        hud.text = "Waiting for camera permission"
    }

    private fun showPermissionDenied() {
        val permanent = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        permissionMessage.setText(R.string.permission_needed)
        if (permanent) {
            permissionButton.setText(R.string.open_settings)
            panelAction = {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        } else {
            permissionButton.setText(R.string.grant_permission)
            panelAction = { permissionLauncher.launch(Manifest.permission.CAMERA) }
        }
        permissionPanel.visibility = View.VISIBLE
        hud.text = "Camera permission denied"
    }

    override fun onCameraState(state: CameraController.State, message: String) {
        hud.text = message
        if (state == CameraController.State.ERROR) {
            permissionMessage.text = message
            permissionButton.text = "Retry camera"
            panelAction = { permissionPanel.visibility = View.GONE; startCamera() }
            permissionPanel.visibility = View.VISIBLE
        }
    }

    // ---- modes ---------------------------------------------------------------------------------

    private fun applyModeViews() {
        val vr = settings.vrMode
        previewView.visibility = if (vr) View.GONE else View.VISIBLE
        glView.visibility = if (vr) View.VISIBLE else View.GONE
        touchLayer.visibility = if (vr) View.VISIBLE else View.GONE
        hud.visibility = if (vr) View.GONE else View.VISIBLE
        cursorView.visibility = View.GONE
        wm.setVrMode(vr, settings.lowPerformance)
    }

    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ---- HostActions ---------------------------------------------------------------------------

    override fun toggleVr() {
        settings.vrMode = !settings.vrMode
        renderer.invalidateProvider()
        camera.stop()
        applyModeViews()
        if (settings.vrMode) {
            handler.postDelayed({ head.recenter() }, 700) // VR camera restarts from the GL surface callback
        } else {
            startCamera()
        }
    }

    override fun recenter() = head.recenter()

    override fun applyPerformance() {
        wm.setVrMode(settings.vrMode, settings.lowPerformance)
        startCamera()
    }

    override fun applyHandTracking() = startCamera()

    override fun retryCamera() = startCamera()

    override fun requestScreenCapture() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    override fun stopScreenCapture() {
        ScreenCaptureService.stop(this)
    }

    override fun capabilitiesSummary(): String =
        DeviceCapabilities.detect(this).summary() +
            "\nHead tracking: ${if (head.available) "yes" else "NO (view is head-locked)"}" +
            "\nHand tracking: ${if (hand.ready) "ready" else "unavailable"}"

    // ---- GestureEngine.Listener ------------------------------------------------------------------

    override fun onHand(nx: Float, ny: Float) = interaction.onHandMove(nx, ny)
    override fun onPinch(down: Boolean) = interaction.onPinch(down)
    override fun onHandLost() = interaction.onHandLost()
    override fun onMenuGesture() = wm.toggle(WindowType.DOCK)
}
