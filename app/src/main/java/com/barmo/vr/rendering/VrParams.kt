package com.barmo.vr.rendering

import com.barmo.vr.windows.VrWindow
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Pure geometry/math shared by the renderer, interaction controller, and unit tests. */
object VrParams {
    const val FOV_Y = 80f
    @Volatile var eyeAspect = 1.1f

    data class HitResult(val lx: Float, val ly: Float, val t: Float)

    /** Panel width in metres. Angular size is constant with distance (distance changes parallax). */
    fun widthM(w: VrWindow, dist: Float, scale: Float): Float =
        widthM(w.widthPx, dist, scale * w.sizeFactor)

    fun widthM(widthPx: Int, dist: Float, scale: Float): Float =
        widthPx / 720f * 0.73f * dist * scale

    fun heightM(w: VrWindow, dist: Float, scale: Float): Float =
        heightM(w.widthPx, w.heightPx, dist, scale * w.sizeFactor)

    fun heightM(widthPx: Int, heightPx: Int, dist: Float, scale: Float): Float =
        widthM(widthPx, dist, scale) * heightPx / widthPx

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
    fun dirHead(ndcX: Float, ndcY: Float, out: FloatArray, aspect: Float = eyeAspect, fovYDeg: Float = FOV_Y) {
        val tanH = tan(Math.toRadians(fovYDeg / 2.0)).toFloat()
        val dx = ndcX * tanH * aspect
        val dy = ndcY * tanH
        val len = sqrt(dx * dx + dy * dy + 1f)
        out[0] = dx / len; out[1] = dy / len; out[2] = -1f / len
    }

    /**
     * Pure ray/quad intersection against a panel placed at (yawDeg, pitchDeg, dist) facing the origin.
     * Returns normalized local coordinates (lx: 0..1 left-to-right, ly: 0..1 top-to-bottom) and hit distance t.
     */
    fun rayPlaneHit(
        rayDir: FloatArray,
        yawDeg: Float,
        pitchDeg: Float,
        dist: Float,
        widthM: Float,
        heightM: Float,
        requireInside: Boolean,
    ): HitResult? {
        val c = floatArrayOf(0f, 0f, -dist); rotYX(c, yawDeg, pitchDeg)
        val n = floatArrayOf(0f, 0f, 1f); rotYX(n, yawDeg, pitchDeg)
        val r = floatArrayOf(1f, 0f, 0f); rotYX(r, yawDeg, pitchDeg)
        val u = floatArrayOf(0f, 1f, 0f); rotYX(u, yawDeg, pitchDeg)
        val denom = rayDir[0] * n[0] + rayDir[1] * n[1] + rayDir[2] * n[2]
        if (denom >= -1e-4f) return null
        val cn = c[0] * n[0] + c[1] * n[1] + c[2] * n[2]
        val t = cn / denom
        if (t <= 0f) return null
        val px = rayDir[0] * t - c[0]
        val py = rayDir[1] * t - c[1]
        val pz = rayDir[2] * t - c[2]
        val lx = (px * r[0] + py * r[1] + pz * r[2]) / widthM + 0.5f
        val ly = 0.5f - (px * u[0] + py * u[1] + pz * u[2]) / heightM
        if (requireInside && (lx < 0f || lx > 1f || ly < 0f || ly > 1f)) return null
        return HitResult(lx, ly, t)
    }

    /**
     * Maps normalized hand coordinates (0..1 in the upright camera image) into normalized viewport coordinates
     * (0..1 in the fill-cropped eye view or 2D PreviewView).
     */
    fun mapCameraToEye(
        nx: Float,
        ny: Float,
        camW: Int,
        camH: Int,
        camRotDeg: Int,
        vpW: Int,
        vpH: Int,
        out: FloatArray,
    ) {
        if (camW <= 0 || camH <= 0 || vpW <= 0 || vpH <= 0) {
            out[0] = nx.coerceIn(0f, 1f)
            out[1] = ny.coerceIn(0f, 1f)
            return
        }
        val camAspect = if (camRotDeg % 180 == 0) camW.toFloat() / camH else camH.toFloat() / camW
        val vpAspect = vpW.toFloat() / vpH
        var ex = nx
        var ey = ny
        if (camAspect > vpAspect) {
            // Camera image is wider than viewport: left/right edges are cropped.
            val visibleFrac = vpAspect / camAspect
            ex = (nx - 0.5f) / visibleFrac + 0.5f
        } else if (camAspect < vpAspect) {
            // Camera image is taller than viewport: top/bottom edges are cropped.
            val visibleFrac = camAspect / vpAspect
            ey = (ny - 0.5f) / visibleFrac + 0.5f
        }
        out[0] = ex.coerceIn(0f, 1f)
        out[1] = ey.coerceIn(0f, 1f)
    }
}
