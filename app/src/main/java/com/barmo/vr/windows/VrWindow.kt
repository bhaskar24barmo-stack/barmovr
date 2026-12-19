package com.barmo.vr.windows

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.view.Surface
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One virtual window.
 *  - In 2D mode its [root] view is shown on screen directly.
 *  - In VR mode normal windows are drawn into [bitmap] and uploaded as a GL 2D texture.
 *  - WebView (BROWSER) windows also support a hardware-accelerated [VirtualDisplayHost]
 *    backed by an external OES [SurfaceTexture] so videos/animations render cleanly at 30-60 fps.
 */
class VrWindow(
    val id: Int,
    val type: WindowType,
    val content: WindowContent,
    val root: LinearLayout,
    val titleView: TextView,
    val widthPx: Int,
    val heightPx: Int,
    val prefersHardwareSurface: Boolean = false,
) {
    var yaw = 0f         // degrees, + = right
    var pitch = 0f       // degrees, + = up
    var x = 0f           // 2D-mode position
    var y = 0f
    @Volatile var sizeFactor = 1f
    @Volatile var distFactor = 1f
    @Volatile var pinned = false
    @Volatile var following = false
    @Volatile var visible = true
    @Volatile var hovered = false
    val openedAtMs: Long = android.os.SystemClock.uptimeMillis()

    val bitmap: Bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    val bitmapLock = Any()
    val dirty = AtomicBoolean(false)

    // Optional hardware-accelerated VirtualDisplay + Presentation state (for WebView in VR mode).
    @Volatile var hwActive = false
    @Volatile var hwSurfaceTexture: SurfaceTexture? = null
    @Volatile var hwSurface: Surface? = null
    @Volatile var hwOesTex: Int = 0
    val hwFrameAvailable = AtomicBoolean(false)
    val hwTransform = FloatArray(16)
    private var vdHost: VirtualDisplayHost? = null

    fun setPinUi(pinBtn: TextView?) {
        pinBtn?.text = if (pinned) " [P] " else " [ ] "
        pinBtn?.setTextColor(if (pinned) 0xFFFFD54F.toInt() else 0xFFB0C4D8.toInt())
    }

    fun setFollowUi(followBtn: TextView?) {
        followBtn?.text = if (following) " Follow " else " Place "
        followBtn?.setTextColor(if (following) 0xFF69F0AE.toInt() else 0xFFB0C4D8.toInt())
    }

    /** Must be called on the UI thread. */
    fun paint() {
        if (!visible || hwActive) return
        synchronized(bitmapLock) {
            bitmap.eraseColor(0)
            root.draw(canvas)
        }
        dirty.set(true)
    }

    /** Moves [root] into a private VirtualDisplay Presentation backed by [surface] (UI thread). */
    fun attachHardwareSurface(surface: Surface?, onFocusChange: (android.view.View?) -> Unit) {
        if (!prefersHardwareSurface) return
        if (surface == null) {
            detachHardwareSurface()
            return
        }
        val existing = vdHost
        if (existing != null) {
            existing.updateSurface(surface)
            hwActive = true
            return
        }
        val created = VirtualDisplayHost.attach(this, surface, onFocusChange)
        if (created != null) {
            vdHost = created
            hwActive = true
        } else {
            hwActive = false
        }
    }

    /** Moves [root] back to the activity's normal host ViewGroup (UI thread). */
    fun detachHardwareSurface() {
        vdHost?.release()
        vdHost = null
        hwActive = false
    }

    fun releaseHardware() {
        detachHardwareSurface()
        hwSurface?.release()
        hwSurface = null
        hwSurfaceTexture?.release()
        hwSurfaceTexture = null
        hwOesTex = 0
    }
}
