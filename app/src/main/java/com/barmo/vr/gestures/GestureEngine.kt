package com.barmo.vr.gestures

import android.os.SystemClock
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.hypot

/**
 * Turns 21 hand landmarks into: a smoothed cursor (between thumb and index tip),
 * pinch down/up with hysteresis, and an "open palm held ~1s" menu gesture.
 */
class GestureEngine(private val listener: Listener) {
    interface Listener {
        fun onHand(nx: Float, ny: Float)
        fun onPinch(down: Boolean)
        fun onMenuGesture()
        fun onHandLost()
    }

    private var sx = 0f
    private var sy = 0f
    private var has = false
    private var pinching = false
    private var palmSince = 0L
    private var menuArmed = true

    fun lost() {
        if (pinching) {
            pinching = false
            listener.onPinch(false)
        }
        if (has) listener.onHandLost()
        has = false
        palmSince = 0L
        menuArmed = true
    }

    fun process(lm: List<NormalizedLandmark>) {
        if (lm.size < 21) return
        val thumb = lm[4]
        val index = lm[8]
        val cx = (thumb.x() + index.x()) / 2f
        val cy = (thumb.y() + index.y()) / 2f
        if (!has) { sx = cx; sy = cy; has = true } else { sx += (cx - sx) * 0.45f; sy += (cy - sy) * 0.45f }
        listener.onHand(sx.coerceIn(0f, 1f), sy.coerceIn(0f, 1f))

        val size = dist(lm[0], lm[9]).coerceAtLeast(0.01f)
        val ratio = dist(thumb, index) / size
        if (!pinching && ratio < 0.28f) { pinching = true; listener.onPinch(true) }
        else if (pinching && ratio > 0.42f) { pinching = false; listener.onPinch(false) }

        val w = lm[0]
        fun extended(tip: Int, pip: Int) = dist(w, lm[tip]) > dist(w, lm[pip]) * 1.15f
        val open = !pinching && extended(8, 6) && extended(12, 10) && extended(16, 14) && extended(20, 18) &&
            dist(w, lm[4]) > dist(w, lm[2]) * 1.1f
        val now = SystemClock.uptimeMillis()
        if (open) {
            if (palmSince == 0L) palmSince = now
            if (menuArmed && now - palmSince >= 900) {
                menuArmed = false
                listener.onMenuGesture()
            }
        } else {
            palmSince = 0L
            menuArmed = true
        }
    }

    private fun dist(a: NormalizedLandmark, b: NormalizedLandmark): Float =
        hypot((a.x() - b.x()).toDouble(), (a.y() - b.y()).toDouble()).toFloat()
}
