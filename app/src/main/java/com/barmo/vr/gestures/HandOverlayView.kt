package com.barmo.vr.gestures

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View

/** Transparent 2D overlay that draws the cyber-glove 21-joint hand skeleton and pinch ripple. */
class HandOverlayView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null,
) : View(ctx, attrs) {

    var cursor: CursorState? = null

    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
        color = 0xAA4FC3F7.toInt()
    }
    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xEE9BE7FF.toInt()
    }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF69F0AE.toInt()
    }
    private val pinchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = 0xFFFFD54F.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        val c = cursor ?: return
        if (!c.handVisible || width <= 0 || height <= 0) return

        val pts = c.handPts
        val w = width.toFloat()
        val h = height.toFloat()

        bonePaint.color = if (c.pressed) 0xCCFFD54F.toInt() else 0xAA4FC3F7.toInt()
        for ((a, b) in CursorState.BONES) {
            canvas.drawLine(pts[a * 2] * w, pts[a * 2 + 1] * h, pts[b * 2] * w, pts[b * 2 + 1] * h, bonePaint)
        }

        for (i in 0 until 21) {
            val x = pts[i * 2] * w
            val y = pts[i * 2 + 1] * h
            val isTip = i == 4 || i == 8 || i == 12 || i == 16 || i == 20
            canvas.drawCircle(x, y, if (isTip) 10f else 6f, if (isTip) tipPaint else jointPaint)
        }

        val tx = pts[8] * w; val ty = pts[9] * h
        val ix = pts[16] * w; val iy = pts[17] * h
        pinchPaint.alpha = if (c.pressed) 240 else 110
        canvas.drawLine(tx, ty, ix, iy, pinchPaint)

        val age = SystemClock.uptimeMillis() - c.pinchBurstMs
        if (c.pinchBurstMs > 0L && age in 0L..320L) {
            val f = age / 320f
            pinchPaint.alpha = ((1f - f) * 255).toInt()
            canvas.drawCircle((tx + ix) * 0.5f, (ty + iy) * 0.5f, 18f + 42f * f, pinchPaint)
        }
    }
}
