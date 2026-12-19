package com.barmo.vr.windows

import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One virtual window. In 2D mode its [root] view is shown on screen directly.
 * In VR mode the root is drawn into [bitmap] which the GL renderer uploads as a texture.
 */
class VrWindow(
    val id: Int,
    val type: WindowType,
    val content: WindowContent,
    val root: LinearLayout,
    val titleView: TextView,
    val widthPx: Int,
    val heightPx: Int,
) {
    var yaw = 0f      // degrees, + = right
    var pitch = 0f    // degrees, + = up
    var x = 0f        // 2D-mode position
    var y = 0f
    @Volatile var visible = true

    val bitmap: Bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    val bitmapLock = Any()
    val dirty = AtomicBoolean(false)

    /** Must be called on the UI thread. */
    fun paint() {
        if (!visible) return
        synchronized(bitmapLock) {
            bitmap.eraseColor(0)
            root.draw(canvas)
        }
        dirty.set(true)
    }
}
