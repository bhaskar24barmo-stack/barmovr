package com.barmo.vr

import com.barmo.vr.gestures.GestureEngine
import com.barmo.vr.rendering.VrParams
import com.barmo.vr.tracking.HeadTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class BarmoMathTest {

    @Test
    fun rotYX_yawRightMovesForwardToPositiveX() {
        val v = floatArrayOf(0f, 0f, -1f)
        VrParams.rotYX(v, yawDeg = 90f, pitchDeg = 0f)
        assertEquals(1f, v[0], 1e-4f)
        assertEquals(0f, v[1], 1e-4f)
        assertEquals(0f, v[2], 1e-4f)
    }

    @Test
    fun rotYX_pitchUpMovesForwardToPositiveY() {
        val v = floatArrayOf(0f, 0f, -1f)
        VrParams.rotYX(v, yawDeg = 0f, pitchDeg = 90f)
        assertEquals(0f, v[0], 1e-4f)
        assertEquals(1f, v[1], 1e-4f)
        assertEquals(0f, v[2], 1e-4f)
    }

    @Test
    fun rotYX_preservesLength() {
        val v = floatArrayOf(0.3f, -0.4f, -0.8f)
        val lenBefore = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        VrParams.rotYX(v, yawDeg = 37f, pitchDeg = -22f)
        val lenAfter = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        assertEquals(lenBefore, lenAfter, 1e-4f)
    }

    @Test
    fun rayPlaneHit_straightAheadHitsCenter() {
        val dir = floatArrayOf(0f, 0f, -1f)
        val hit = VrParams.rayPlaneHit(dir, yawDeg = 0f, pitchDeg = 0f, dist = 2.5f, widthM = 2.0f, heightM = 1.2f, requireInside = true)
        assertNotNull(hit)
        assertEquals(0.5f, hit!!.lx, 1e-4f)
        assertEquals(0.5f, hit.ly, 1e-4f)
        assertEquals(2.5f, hit.t, 1e-4f)
    }

    @Test
    fun rayPlaneHit_missOutsideAndBehind() {
        val dir = floatArrayOf(0f, 0f, -1f)
        // Panel placed far right (yaw 60 deg) should not be hit by straight-ahead ray.
        assertNull(VrParams.rayPlaneHit(dir, yawDeg = 60f, pitchDeg = 0f, dist = 2.5f, widthM = 1.0f, heightM = 1.0f, requireInside = true))
        // Panel placed behind user (yaw 180 deg) should return null even when requireInside=false.
        assertNull(VrParams.rayPlaneHit(dir, yawDeg = 180f, pitchDeg = 0f, dist = 2.5f, widthM = 1.0f, heightM = 1.0f, requireInside = false))
    }

    @Test
    fun rayPlaneHit_yawedPanelCenterMatchesRayInSameDirection() {
        val yaw = -35f
        val pitch = 15f
        val dir = floatArrayOf(0f, 0f, -1f)
        VrParams.rotYX(dir, yaw, pitch)
        val hit = VrParams.rayPlaneHit(dir, yawDeg = yaw, pitchDeg = pitch, dist = 3.0f, widthM = 1.5f, heightM = 1.0f, requireInside = true)
        assertNotNull(hit)
        assertEquals(0.5f, hit!!.lx, 1e-4f)
        assertEquals(0.5f, hit.ly, 1e-4f)
        assertEquals(3.0f, hit.t, 1e-4f)
    }

    @Test
    fun rayPlaneHit_topLeftCornerIsLowLxLowLy() {
        // Shoot ray slightly left and up (-x, +y, -1).
        val dir = floatArrayOf(-0.2f, 0.1f, -1f)
        val len = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2])
        dir[0] /= len; dir[1] /= len; dir[2] /= len
        val hit = VrParams.rayPlaneHit(dir, yawDeg = 0f, pitchDeg = 0f, dist = 2.0f, widthM = 2.0f, heightM = 1.0f, requireInside = true)
        assertNotNull(hit)
        assertTrue("Expected lx < 0.5, got ${hit!!.lx}", hit.lx < 0.5f)
        assertTrue("Expected ly < 0.5, got ${hit.ly}", hit.ly < 0.5f)
    }

    @Test
    fun mapCameraToEye_horizontalCropExpandsX() {
        val out = FloatArray(2)
        // 16:9 camera (1.778) shown inside 1:1 eye viewport: visible X fraction is 1 / 1.778 = 0.5625
        VrParams.mapCameraToEye(0.5f, 0.5f, camW = 1600, camH = 900, camRotDeg = 0, vpW = 1000, vpH = 1000, out)
        assertEquals(0.5f, out[0], 1e-4f)
        assertEquals(0.5f, out[1], 1e-4f)

        // Point slightly right of center (0.5 + 0.25 * 0.5625) should map to ~0.75 in eye viewport.
        val nx = 0.5f + 0.25f * (1000f / 1777.7778f)
        VrParams.mapCameraToEye(nx, 0.25f, camW = 1600, camH = 900, camRotDeg = 0, vpW = 1000, vpH = 1000, out)
        assertEquals(0.75f, out[0], 1e-3f)
        assertEquals(0.25f, out[1], 1e-4f)
    }

    @Test
    fun pinchDetector_hysteresisWorks() {
        val det = GestureEngine.PinchDetector(downThreshold = 0.28f, upThreshold = 0.42f)
        assertFalse(det.pinching)
        assertNull(det.update(0.50f))
        assertNull(det.update(0.30f))     // above down threshold
        assertEquals(true, det.update(0.27f))
        assertTrue(det.pinching)
        assertNull(det.update(0.35f))     // inside hysteresis band -> stays pinched
        assertTrue(det.pinching)
        assertNull(det.update(0.41f))
        assertEquals(false, det.update(0.43f))
        assertFalse(det.pinching)

        det.update(0.20f)
        assertTrue(det.reset())
        assertFalse(det.pinching)
        assertFalse(det.reset())
    }

    @Test
    fun smoothAlpha_isSteadierWhenStillAndFasterWhenMoving() {
        val still = GestureEngine.smoothAlpha(0.002f, 0.002f)
        val fast = GestureEngine.smoothAlpha(0.2f, 0.1f)
        assertTrue("Expected fast ($fast) > still ($still)", fast > still)
        assertTrue(still in 0.19f..0.25f)
        assertTrue(fast in 0.7f..0.76f)
    }

    @Test
    fun headTracker_remapRotation90And270VerticalFacingNorthGiveIdentity() {
        // Phone upright in headset, ROTATION_90 (top points West, USB East, right edge Up, screen South, back camera North).
        // Columns of row-major R (device -> ENU): X_dev=(0,0,1), Y_dev=(-1,0,0), Z_dev=(0,-1,0)
        val r90 = floatArrayOf(
            0f, -1f, 0f, 0f,
            0f, 0f, -1f, 0f,
            1f, 0f, 0f, 0f,
            0f, 0f, 0f, 1f,
        )
        val out90 = FloatArray(16)
        HeadTracker.remapRowMajor(r90, 90, out90)
        // Expected remapped row-major: +X_new = East (1,0,0), +Y_new = Up (0,0,1), +Z_new = South (0,-1,0)
        assertEquals(1f, out90[0], 1e-4f)
        assertEquals(0f, out90[4], 1e-4f)
        assertEquals(0f, out90[8], 1e-4f)
        assertEquals(0f, out90[1], 1e-4f)
        assertEquals(0f, out90[5], 1e-4f)
        assertEquals(1f, out90[9], 1e-4f)
        assertEquals(0f, out90[2], 1e-4f)
        assertEquals(-1f, out90[6], 1e-4f)
        assertEquals(0f, out90[10], 1e-4f)

        // Phone upright in headset, ROTATION_270 (top points East, USB West, right edge Down, screen South, back camera North).
        val r270 = floatArrayOf(
            0f, 1f, 0f, 0f,
            0f, 0f, -1f, 0f,
            -1f, 0f, 0f, 0f,
            0f, 0f, 0f, 1f,
        )
        val out270 = FloatArray(16)
        HeadTracker.remapRowMajor(r270, 270, out270)
        assertEquals(1f, out270[0], 1e-4f)
        assertEquals(1f, out270[9], 1e-4f)
        assertEquals(-1f, out270[6], 1e-4f)
    }

    @Test
    fun headTracker_yawPitchFromViewMatrixExtractsHeadingRightPositive() {
        // View matrix for head turned +30 deg RIGHT (clockwise from above):
        // world->head rotates by +30 deg about +Y in OpenGL column-major.
        val rad = Math.toRadians(30.0)
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        // Column-major rotate(+30, 0, 1, 0): col0=(c,0,-s), col1=(0,1,0), col2=(s,0,c)
        val v = floatArrayOf(
            c, 0f, -s, 0f,
            0f, 1f, 0f, 0f,
            s, 0f, c, 0f,
            0f, 0f, 0f, 1f,
        )
        val (yaw, pitch) = HeadTracker.yawPitchFromViewMatrix(v)
        assertEquals(30f, yaw, 1e-3f)
        assertTrue(abs(pitch) < 1e-3f)
    }
}
