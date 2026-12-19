package com.barmo.vr.gestures

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.barmo.vr.rendering.VrParams
import com.barmo.vr.settings.BarmoSettings
import com.barmo.vr.tracking.HeadTracker
import com.barmo.vr.windows.VrWindow
import com.barmo.vr.windows.WindowManagerVR
import com.barmo.vr.windows.WindowType
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * One pointer fed by hand tracking, phone touch, or gaze-dwell.
 * 2D mode: synthesises touch events on the on-screen window host.
 * VR mode: casts a ray from the head through the cursor, finds the panel hit,
 * and dispatches touch events, drags the panel via title bar (unless pinned),
 * or resizes the panel via the bottom-right corner grip.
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
    private var resizing: VrWindow? = null
    private var resizeStartSize = 1f
    private var resizeStartLx = 0f
    private var dragYawOff = 0f
    private var dragPitchOff = 0f
    private var lastLx = 0f
    private var lastLy = 0f

    private var dwellWin: VrWindow? = null
    private var dwellLx = 0f
    private var dwellLy = 0f
    private var dwellStart = 0L
    private var dwellCooldownUntil = 0L

    private val dir = FloatArray(3)
    private val view = FloatArray(16)
    private val mapped = FloatArray(2)

    // ---- camera geometry for hand cursor mapping ----------------------------------------------
    @Volatile var camW = 640
    @Volatile var camH = 480
    @Volatile var camRotDeg = 0
    @Volatile var vpW = 1
    @Volatile var vpH = 1

    // ---- inputs -----------------------------------------------------------------------------

    fun onHandMove(rawX: Float, rawY: Float) {
        handActive = true
        lastHandMs = SystemClock.uptimeMillis()
        cursor.handVisible = true
        if (settings.vrMode) {
            VrParams.mapCameraToEye(rawX, rawY, camW, camH, camRotDeg, vpW, vpH, mapped)
        } else {
            VrParams.mapCameraToEye(rawX, rawY, camW, camH, camRotDeg, host.width, host.height, mapped)
        }
        pointerMove(mapped[0], mapped[1])
    }

    fun onHandLandmarks(lm: List<NormalizedLandmark>, palmCharge: Float) {
        val w = if (settings.vrMode) vpW else host.width
        val h = if (settings.vrMode) vpH else host.height
        val n = minOf(lm.size, 21)
        for (i in 0 until n) {
            VrParams.mapCameraToEye(lm[i].x(), lm[i].y(), camW, camH, camRotDeg, w, h, mapped)
            cursor.handPts[i * 2] = mapped[0]
            cursor.handPts[i * 2 + 1] = mapped[1]
        }
        cursor.thumbX = cursor.handPts[8]
        cursor.thumbY = cursor.handPts[9]
        cursor.indexX = cursor.handPts[16]
        cursor.indexY = cursor.handPts[17]
        cursor.palmCharge = palmCharge
    }

    fun onPinch(down: Boolean) {
        if (down) {
            cursor.pinchBurstMs = SystemClock.uptimeMillis()
            pointerDown()
        } else {
            pointerUp()
        }
    }

    /** Two-hand pinch spread scales distance factor (push/pull) of the hovered or front window. */
    fun onTwoHandScale(factor: Float) {
        val w = hover?.win ?: wm.windows.lastOrNull { it.type != WindowType.DOCK } ?: return
        if (w.pinned) return
        w.distFactor = (w.distFactor / factor).coerceIn(0.6f, 2.0f)
    }

    fun onHandLost() {
        handActive = false
        cursor.handVisible = false
        if (pressed) pointerUp()
        cursorView.visibility = View.GONE
        if (!settings.gazeDwell) cursor.visible = false
    }

    /** Phone touch while in VR mode: each eye shows the same scene, so fold x into one eye. */
    fun onTouch(ev: MotionEvent, viewWidth: Int) {
        lastTouchMs = SystemClock.uptimeMillis()
        val half = (viewWidth / 2f).coerceAtLeast(1f)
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
            if (!w.pinned) {
                rayScene(dir)
                val yaw = Math.toDegrees(atan2(dir[0].toDouble(), (-dir[2]).toDouble())).toFloat()
                val pitch = Math.toDegrees(asin(dir[1].coerceIn(-1f, 1f).toDouble())).toFloat()
                w.yaw = yaw + dragYawOff
                w.pitch = (pitch + dragPitchOff).coerceIn(-80f, 80f)
            }
        }
        resizing?.let { w ->
            if (!w.pinned) {
                rayScene(dir)
                val dist = settings.distanceM * w.distFactor
                hitWindow(w, dir, dist, settings.sizeScale, false)?.let { h ->
                    val delta = (h.lx - resizeStartLx) / w.widthPx.toFloat()
                    w.sizeFactor = (resizeStartSize + delta * 1.4f).coerceIn(0.55f, 1.8f)
                }
            }
        }
        target?.let { w ->
            rayScene(dir)
            val dist = settings.distanceM * w.distFactor
            hitWindow(w, dir, dist, settings.sizeScale, false)?.let { h ->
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

        // Check bottom-right corner resize grip (non-dock, unpinned).
        if (h.win.type != WindowType.DOCK && !h.win.pinned &&
            h.lx > h.win.widthPx - WindowManagerVR.RESIZE_W &&
            h.ly > h.win.heightPx - WindowManagerVR.RESIZE_H
        ) {
            resizing = h.win
            resizeStartSize = h.win.sizeFactor
            resizeStartLx = h.lx
            return
        }

        // Check title bar drag zone (exclude depth, follow, pin, and close buttons).
        val titleRightExclude = WindowManagerVR.CLOSE_W + if (h.win.type != WindowType.DOCK) {
            WindowManagerVR.PIN_W + WindowManagerVR.FOLLOW_W + WindowManagerVR.DEPTH_W * 2
        } else 0
        if (h.ly < WindowManagerVR.TITLE_H && h.lx < h.win.widthPx - titleRightExclude) {
            if (!h.win.pinned) {
                rayScene(dir)
                val yaw = Math.toDegrees(atan2(dir[0].toDouble(), (-dir[2]).toDouble())).toFloat()
                val pitch = Math.toDegrees(asin(dir[1].coerceIn(-1f, 1f).toDouble())).toFloat()
                dragYawOff = h.win.yaw - yaw
                dragPitchOff = h.win.pitch - pitch
                dragging = h.win
            }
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
        resizing = null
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
        val movedFar = h != null && dwellWin === h.win &&
            hypot((h.lx - dwellLx).toDouble(), (h.ly - dwellLy).toDouble()) > GAZE_MOVE_PX
        if (h == null || h.win !== dwellWin || movedFar) {
            dwellWin = h?.win
            dwellLx = h?.lx ?: 0f
            dwellLy = h?.ly ?: 0f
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
        val baseDist = settings.distanceM
        val s = settings.sizeScale
        for (w in wm.windows.toList().asReversed()) {
            val h = hitWindow(w, dir, baseDist * w.distFactor, s, true)
            if (h != null) { best = h; break }
        }
        hover?.win?.hovered = false
        best?.win?.hovered = true
        hover = best
        cursor.hovering = best != null
        cursor.dist = best?.t ?: baseDist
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
        val wM = VrParams.widthM(w, dist, scale)
        val hM = VrParams.heightM(w, dist, scale)
        val res = VrParams.rayPlaneHit(d3, w.yaw, w.pitch, dist, wM, hM, requireInside) ?: return null
        return Hit(w, res.lx * w.widthPx, res.ly * w.heightPx, res.t)
    }

    companion object {
        private const val DWELL_MS = 1500f
        private const val GAZE_MOVE_PX = 80.0
    }
}
