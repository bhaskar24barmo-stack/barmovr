package com.barmo.vr.rendering

import com.barmo.vr.windows.VrWindow
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Geometry shared by the renderer and the ray-casting in the interaction controller. */
object VrParams {
    const val FOV_Y = 80f
    @Volatile var eyeAspect = 1.1f

    /** Panel width in metres. Chosen so angular size does not depend on distance (distance only changes parallax). */
    fun widthM(w: VrWindow, dist: Float, scale: Float) = w.widthPx / 720f * 0.73f * dist * scale
    fun heightM(w: VrWindow, dist: Float, scale: Float) = widthM(w, dist, scale) * w.heightPx / w.widthPx

    /** Rotates v by pitch (about X) then yaw (about Y, +yaw = to the right). Same maths as the GL model matrix. */
    fun rotYX(v: FloatArray, yawDeg: Float, pitchDeg: Float) {
        val b = Math.toRadians(pitchDeg.toDouble())
        val cb = cos(b).toFloat(); val sb = sin(b).toFloat()
        val y = v[1] * cb - v[2] * sb
        val z = v[1] * sb + v[2] * cb
        v[1] = y; v[2] = z
        val a = Math.toRadians((-yawDeg).toDouble())
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        val x2 = v[0] * ca + v[2] * sa
        val z2 = -v[0] * sa + v[2] * ca
        v[0] = x2; v[2] = z2
    }

    /** Unit direction in head space through an eye-viewport point given in NDC (-1..1). */
    fun dirHead(ndcX: Float, ndcY: Float, out: FloatArray) {
        val tanH = tan(Math.toRadians(FOV_Y / 2.0)).toFloat()
        val dx = ndcX * tanH * eyeAspect
        val dy = ndcY * tanH
        val len = sqrt(dx * dx + dy * dy + 1f)
        out[0] = dx / len; out[1] = dy / len; out[2] = -1f / len
    }
}
