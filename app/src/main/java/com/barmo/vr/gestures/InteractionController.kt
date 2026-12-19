package com.barmo.vr.gestures

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.barmo.vr.rendering.VrParams
import com.barmo.vr.settings.BarmoSettings
import com.barmo.vr.tracking.HeadTracker
import com.barmo.vr.windows.VrWindow
import com.barmo.vr.windows.WindowManagerVR
import kotlin.math.asin
import kotlin.math.atan2

/**
 * One pointer fed by hand tracking, phone touch, or gaze-dwell.
 * 2D mode: synthesises touch events on the on-screen window host.
 * VR mode: casts a ray from the head through the cursor, finds the panel hit,
 * and dispatches touch events (or drags the panel when its title bar is pinched).
 */
class InteractionController(
    private val host: View,
    private val wm: WindowManagerVR,
    private val head: HeadTracker,
    private val settings: BarmoSettings,
    val cursor: CursorState,
    private val cursorView: View,
) {
    private class Hit(val win: VrWindow, val lx: Float, val ly: Float, val t: Float)

    private var handActive = false
    private var lastHandMs = 0L
    private var lastTouchMs = 0L
    private var pressed = false
    private var downTime = 0L
    private var nx = 0.5f
    private var ny = 0.5f

    private var hover: Hit? = null
    private var target: VrWindow? = null
    private var dragging: VrWindow? = null
    private var dragYawOff = 0f
    private var dragPitchOff = 0f
    private var lastLx = 0f
    private var lastLy = 0f

    private var dwellWin: VrWindow? = null
    private var dwellStart = 0L
    private var dwellCooldownUntil = 0L

    private val dir = FloatArray(3)
    private val view = FloatArray(16)

    // ---- inputs -----------------------------------------------------------------------------

    fun onHandMove(x: Float, y: Float) {
        handActive = true
        lastHandMs = SystemClock.uptimeMillis()
        pointerMove(x, y)
    }

    fun onPinch(down: Boolean) {
        if (down) pointerDown() else pointerUp()
    }

    fun onHandLost() {
        handActive = false
        if (pressed) pointerUp()
        cursorView.visibility = View.GONE
        if (!settings.gazeDwell) cursor.visible = false
    }

    /** Phone touch while in VR mode: each eye shows the same scene, so fold x into one eye. */
    fun onTouch(ev: MotionEvent, viewWidth: Int) {
        lastTouchMs = SystemClock.uptimeMillis()
        val half = viewWidth / 2f
        val x = (ev.x % half) / half
        val y = ev.y / host.height.coerceAtLeast(1)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pointerMove(x, y); pointerDown() }
            MotionEvent.ACTION_MOVE -> pointerMove(x, y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pointerUp()
        }
    }

    /** Called ~30x/second from the activity. Handles hand timeout, gaze dwell, cursor refresh. */
    fun tick() {
        val now = SystemClock.uptimeMillis()
        if (handActive && now - lastHandMs > 400) onHandLost()
        if (!settings.vrMode) return
        val touching = now - lastTouchMs < 3000
        if (!handActive && !touching && settings.gazeDwell) {
            nx = 0.5f; ny = 0.5f
            update3D()
            gaze(now)
        } else if (handActive || touching) {
            update3D() // head may have moved
        }
    }

    // ---- pointer core -------------------------------------------------------------------------

    private fun pointerMove(x: Float, y: Float) {
        nx = x.coerceIn(0f, 1f); ny = y.coerceIn(0f, 1f)
        if (!settings.vrMode) {
            cursorView.visibility = View.VISIBLE
            cursorView.x = nx * host.width - cursorView.width / 2f
            cursorView.y = ny * host.height - cursorView.height / 2f
            if (pressed) dispatch2D(MotionEvent.ACTION_MOVE)
            return
        }
        update3D()
        if (!pressed) return
        dragging?.let { w ->
            rayScene(dir)
            val yaw = Math.toDegrees(atan2(dir[0].toDouble(), (-dir[2]).toDouble())).toFloat()
            val pitch = Math.toDegrees(asin(dir[1].coerceIn(-1f, 1f).toDouble())).toFloat()
            w.yaw = yaw + dragYawOff
            w.pitch = (pitch + dragPitchOff).coerceIn(-80f, 80f)
        }
        target?.let { w ->
            rayScene(dir)
            hitWindow(w, dir, settings.distanceM, settings.sizeScale, false)?.let { h ->
                send(w, MotionEvent.ACTION_MOVE, h.lx.coerceIn(0f, w.widthPx - 1f), h.ly.coerceIn(0f, w.heightPx - 1f))
            }
        }
    }

    private fun pointerDown() {
        if (pressed) return
        pressed = true
        cursor.pressed = true
        downTime = SystemClock.uptimeMillis()
        if (!settings.vrMode) { dispatch2D(MotionEvent.ACTION_DOWN); return }
        val h = hover ?: return
        wm.front(h.win)
        if (h.ly < WindowManagerVR.TITLE_H && h.lx < h.win.widthPx - WindowManagerVR.CLOSE_W) {
            rayScene(dir)
            val yaw = Math.toDegrees(atan2(dir[0].toDouble(), (-dir[2]).toDouble())).toFloat()
            val pitch = Math.toDegrees(asin(dir[1].coerceIn(-1f, 1f).toDouble())).toFloat()
            dragYawOff = h.win.yaw - yaw
            dragPitchOff = h.win.pitch - pitch
            dragging = h.win
            return
        }
        target = h.win
        send(h.win, MotionEvent.ACTION_DOWN, h.lx, h.ly)
    }

    private fun pointerUp() {
        if (!pressed) return
        pressed = false
        cursor.pressed = false
        if (!settings.vrMode) { dispatch2D(MotionEvent.ACTION_UP); return }
        dragging = null
        target?.let { send(it, MotionEvent.ACTION_UP, lastLx, lastLy) }
        target = null
    }

    private fun dispatch2D(action: Int) {
        val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, nx * host.width, ny * host.height, 0)
        host.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun send(w: VrWindow, action: Int, x: Float, y: Float) {
        lastLx = x; lastLy = y
        val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        w.root.dispatchTouchEvent(ev)
        ev.recycle()
    }

    // ---- gaze dwell ---------------------------------------------------------------------------

    private fun gaze(now: Long) {
        val h = hover
        if (h == null || h.win !== dwellWin) {
            dwellWin = h?.win
            dwellStart = now
            cursor.progress = 0f
            return
        }
        if (now < dwellCooldownUntil) { cursor.progress = 0f; return }
        val p = (now - dwellStart) / DWELL_MS
        cursor.progress = p.coerceAtMost(1f)
        if (p >= 1f) {
            pointerDown()
            pointerUp()
            dwellCooldownUntil = now + 1200
            dwellStart = now + 1200
            cursor.progress = 0f
        }
    }

    // ---- ray casting --------------------------------------------------------------------------

    private fun update3D() {
        val ndcX = nx * 2f - 1f
        val ndcY = 1f - ny * 2f
        cursor.ndcX = ndcX
        cursor.ndcY = ndcY
        rayScene(dir)
        var best: Hit? = null
        val d = settings.distanceM
        val s = settings.sizeScale
        for (w in wm.windows.toList().asReversed()) {
            val h = hitWindow(w, dir, d, s, true)
            if (h != null) { best = h; break }
        }
        hover = best
        cursor.dist = best?.t ?: d
        cursor.visible = true
    }

    /** Unit ray direction in scene space for the current cursor position. */
    private fun rayScene(out: FloatArray) {
        val dh = FloatArray(3)
        VrParams.dirHead(cursor.ndcX, cursor.ndcY, dh)
        head.viewMatrix(view)
        // scene = V^T * head
        out[0] = view[0] * dh[0] + view[1] * dh[1] + view[2] * dh[2]
        out[1] = view[4] * dh[0] + view[5] * dh[1] + view[6] * dh[2]
        out[2] = view[8] * dh[0] + view[9] * dh[1] + view[10] * dh[2]
    }

    private fun hitWindow(w: VrWindow, d3: FloatArray, dist: Float, scale: Float, requireInside: Boolean): Hit? {
        if (!w.visible) return null
        val c = floatArrayOf(0f, 0f, -dist); VrParams.rotYX(c, w.yaw, w.pitch)
        val n = floatArrayOf(0f, 0f, 1f); VrParams.rotYX(n, w.yaw, w.pitch)
        val r = floatArrayOf(1f, 0f, 0f); VrParams.rotYX(r, w.yaw, w.pitch)
        val u = floatArrayOf(0f, 1f, 0f); VrParams.rotYX(u, w.yaw, w.pitch)
        val denom = d3[0] * n[0] + d3[1] * n[1] + d3[2] * n[2]
        if (denom >= -1e-4f) return null
        val cn = c[0] * n[0] + c[1] * n[1] + c[2] * n[2]
        val t = cn / denom
        if (t <= 0f) return null
        val px = d3[0] * t - c[0]
        val py = d3[1] * t - c[1]
        val pz = d3[2] * t - c[2]
        val wM = VrParams.widthM(w, dist, scale)
        val hM = VrParams.heightM(w, dist, scale)
        val lx = (px * r[0] + py * r[1] + pz * r[2]) / wM + 0.5f
        val ly = 0.5f - (px * u[0] + py * u[1] + pz * u[2]) / hM
        if (requireInside && (lx < 0f || lx > 1f || ly < 0f || ly > 1f)) return null
        return Hit(w, lx * w.widthPx, ly * w.heightPx, t)
    }

    companion object {
        private const val DWELL_MS = 1500f
    }
}
