package com.barmo.vr.gestures

import android.os.SystemClock
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.hypot

/**
 * Turns hand landmarks into:
 *   - a velocity-adaptive smoothed cursor (between thumb and index tip),
 *   - pinch down/up with hysteresis,
 *   - an "open palm held ~0.9s" menu gesture,
 *   - optional two-hand pinch-spread distance ratio.
 */
class GestureEngine(private val listener: Listener) {
    interface Listener {
        fun onHand(nx: Float, ny: Float)
        fun onFingertips(tx: Float, ty: Float, ix: Float, iy: Float) {}
        fun onPinch(down: Boolean)
        fun onMenuGesture()
        fun onHandLost()
        fun onTwoHandScale(factor: Float) {}
    }

    private var sx = 0f
    private var sy = 0f
    private var has = false
    private val pinch = PinchDetector()
    private var palmSince = 0L
    private var menuArmed = true
    private var lastTwoHandDist = 0f

    fun lost() {
        if (pinch.reset()) listener.onPinch(false)
        if (has) listener.onHandLost()
        has = false
        palmSince = 0L
        menuArmed = true
        lastTwoHandDist = 0f
    }

    fun process(hands: List<List<NormalizedLandmark>>) {
        if (hands.isEmpty()) {
            lost()
            return
        }
        processPrimary(hands[0])
        if (hands.size >= 2) processTwoHand(hands[0], hands[1]) else lastTwoHandDist = 0f
    }

    @JvmName("processSingleHand")
    fun process(lm: List<NormalizedLandmark>) = process(listOf(lm))

    private fun processPrimary(lm: List<NormalizedLandmark>) {
        if (lm.size < 21) return
        val thumb = lm[4]
        val index = lm[8]
        val cx = (thumb.x() + index.x()) / 2f
        val cy = (thumb.y() + index.y()) / 2f
        if (!has) {
            sx = cx; sy = cy; has = true
        } else {
            val alpha = smoothAlpha(cx - sx, cy - sy)
            sx += (cx - sx) * alpha
            sy += (cy - sy) * alpha
        }
        listener.onHand(sx.coerceIn(0f, 1f), sy.coerceIn(0f, 1f))
        listener.onFingertips(
            thumb.x().coerceIn(0f, 1f), thumb.y().coerceIn(0f, 1f),
            index.x().coerceIn(0f, 1f), index.y().coerceIn(0f, 1f),
        )

        val size = dist(lm[0], lm[9]).coerceAtLeast(0.01f)
        val ratio = dist(thumb, index) / size
        pinch.update(ratio)?.let { listener.onPinch(it) }

        val w = lm[0]
        fun extended(tip: Int, pip: Int) = dist(w, lm[tip]) > dist(w, lm[pip]) * 1.15f
        val open = !pinch.pinching && extended(8, 6) && extended(12, 10) && extended(16, 14) && extended(20, 18) &&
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

    private fun processTwoHand(a: List<NormalizedLandmark>, b: List<NormalizedLandmark>) {
        if (a.size < 21 || b.size < 21) { lastTwoHandDist = 0f; return }
        val rA = dist(a[4], a[8]) / dist(a[0], a[9]).coerceAtLeast(0.01f)
        val rB = dist(b[4], b[8]) / dist(b[0], b[9]).coerceAtLeast(0.01f)
        if (rA < PINCH_DOWN && rB < PINCH_DOWN) {
            val d = dist(a[8], b[8]).coerceAtLeast(0.02f)
            if (lastTwoHandDist > 0f) {
                val factor = (d / lastTwoHandDist).coerceIn(0.85f, 1.18f)
                listener.onTwoHandScale(factor)
            }
            lastTwoHandDist = d
        } else {
            lastTwoHandDist = 0f
        }
    }

    private fun dist(a: NormalizedLandmark, b: NormalizedLandmark): Float =
        hypot((a.x() - b.x()).toDouble(), (a.y() - b.y()).toDouble()).toFloat()

    /** Pure-Kotlin pinch hysteresis state machine (easily unit-tested). */
    class PinchDetector(
        private val downThreshold: Float = PINCH_DOWN,
        private val upThreshold: Float = PINCH_UP,
    ) {
        var pinching: Boolean = false
            private set

        /** Returns true/false only when state changes, otherwise null. */
        fun update(ratio: Float): Boolean? {
            if (!pinching && ratio < downThreshold) {
                pinching = true
                return true
            }
            if (pinching && ratio > upThreshold) {
                pinching = false
                return false
            }
            return null
        }

        /** Resets to unpinched; returns true if it had been pinching. */
        fun reset(): Boolean {
            val was = pinching
            pinching = false
            return was
        }
    }

    companion object {
        const val PINCH_DOWN = 0.28f
        const val PINCH_UP = 0.42f

        /** Adaptive smoothing: steadier on tiny jitter, snappier on fast hand moves. */
        fun smoothAlpha(dx: Float, dy: Float): Float {
            val speed = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            return (0.20f + (speed * 6f).coerceIn(0f, 0.55f))
        }
    }
}
