package com.barmo.vr.windows

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

/**
 * Hosts a [VrWindow]'s root View inside a private [VirtualDisplay] + [Presentation] backed by an
 * OpenGL external OES [SurfaceTexture]. This gives WebView full GPU hardware acceleration
 * (including HTML5 video, YouTube, smooth scrolling) with zero software Bitmap copy.
 *
 * Returns null gracefully if a device ROM rejects Presentation creation, allowing fallback to
 * software Canvas rendering in [VrWindow.paint].
 */
class VirtualDisplayHost private constructor(
    private val win: VrWindow,
    private val originalParent: ViewGroup,
    private val originalLp: ViewGroup.LayoutParams,
    private val virtualDisplay: VirtualDisplay,
    private val presentation: WindowPresentation,
) {
    fun updateSurface(surface: Surface) {
        try {
            virtualDisplay.surface = surface
        } catch (e: Exception) {
            Log.w(TAG, "updateSurface failed for window ${win.id}", e)
        }
    }

    fun release() {
        try {
            presentation.dismiss()
        } catch (_: Exception) {
        }
        try {
            (win.root.parent as? ViewGroup)?.removeView(win.root)
            originalParent.addView(win.root, originalLp)
        } catch (e: Exception) {
            Log.w(TAG, "Failed restoring root view for window ${win.id}", e)
        }
        try {
            virtualDisplay.release()
        } catch (_: Exception) {
        }
    }

    private class WindowPresentation(
        ctx: Context,
        display: Display,
        private val content: View,
        private val w: Int,
        private val h: Int,
        private val onFocusChange: (View?) -> Unit,
    ) : Presentation(ctx, display) {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(w, h)
            window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            setContentView(content, ViewGroup.LayoutParams(w, h))
            window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, newFocus ->
                onFocusChange(newFocus)
            }
        }
    }

    companion object {
        private const val TAG = "BarmoVD"

        fun attach(
            win: VrWindow,
            surface: Surface,
            onFocusChange: (View?) -> Unit,
        ): VirtualDisplayHost? {
            val parent = win.root.parent as? ViewGroup ?: return null
            val lp = win.root.layoutParams ?: ViewGroup.LayoutParams(win.widthPx, win.heightPx)
            val ctx = win.root.context
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val dpi = ctx.resources.displayMetrics.densityDpi.coerceAtLeast(160)
            return try {
                val vd = dm.createVirtualDisplay(
                    "barmo-win-${win.id}",
                    win.widthPx,
                    win.heightPx,
                    dpi,
                    surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
                )
                parent.removeView(win.root)
                val pres = WindowPresentation(ctx, vd.display, win.root, win.widthPx, win.heightPx, onFocusChange)
                pres.show()
                VirtualDisplayHost(win, parent, lp, vd, pres)
            } catch (e: Exception) {
                Log.w(TAG, "Hardware VirtualDisplay unavailable for window ${win.id}; falling back to bitmap", e)
                if (win.root.parent == null) parent.addView(win.root, lp)
                null
            }
        }
    }
}
