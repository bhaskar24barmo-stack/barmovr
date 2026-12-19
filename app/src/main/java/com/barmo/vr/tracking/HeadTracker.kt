package com.barmo.vr.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.Matrix
import android.view.Surface
import android.view.WindowManager
import kotlin.math.asin
import kotlin.math.atan2

/**
 * Head orientation from the phone's rotation-vector sensor. If the phone has no such sensor,
 * [available] is false and the view stays head-locked (panels follow your gaze).
 *
 * Scene frame: +X right, +Y up, -Z forward (OpenGL convention). Panels are placed around -Z.
 */
class HeadTracker(ctx: Context) : SensorEventListener {
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val wmgr = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val sensor: Sensor? =
        sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    val available: Boolean get() = sensor != null

    @Volatile private var rv: FloatArray? = null
    @Volatile private var yawRefDeg = 0f
    private var registered = false

    fun start() {
        if (sensor != null && !registered) registered = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (registered) {
            sm.unregisterListener(this)
            registered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        rv = event.values.clone()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    /** World-to-head view matrix (column-major, OpenGL). Identity when no sensor data. */
    fun viewMatrix(out: FloatArray) {
        val v = rv
        if (v == null) {
            Matrix.setIdentityM(out, 0)
            return
        }
        val r = FloatArray(16)
        val r2 = FloatArray(16)
        SensorManager.getRotationMatrixFromVector(r, v)
        @Suppress("DEPRECATION")
        val rotation = wmgr.defaultDisplay.rotation
        // Map physical device axes to landscape/portrait screen axes:
        // ROTATION_90 (phone turned 90° CCW, top points LEFT): screen +X = -Y_dev, screen +Y = +X_dev
        // ROTATION_270 (phone turned 90° CW, top points RIGHT): screen +X = +Y_dev, screen +Y = -X_dev
        when (rotation) {
            Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, r2)
            Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, r2)
            Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, r2)
            else -> System.arraycopy(r, 0, r2, 0, 16)
        }
        // Scene (x right, y up, -z north) -> ENU (east, north, up), column-major
        val pt = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, -1f, 0f, 0f,
            0f, 0f, 0f, 1f,
        )
        val a = FloatArray(16)
        // Android's row-major device->ENU matrix read as OpenGL column-major equals ENU->device (transpose = inverse).
        Matrix.multiplyMM(a, 0, r2, 0, pt, 0)
        val ry = FloatArray(16)
        Matrix.setRotateM(ry, 0, -yawRefDeg, 0f, 1f, 0f)
        Matrix.multiplyMM(out, 0, a, 0, ry, 0)
    }

    /** Returns the current head look direction as (yawDeg, pitchDeg) in scene space (+yaw = right, +pitch = up). */
    fun lookYawPitch(): Pair<Float, Float> {
        val m = FloatArray(16)
        viewMatrix(m)
        return yawPitchFromViewMatrix(m)
    }

    /** Makes the current facing direction the new "straight ahead". */
    fun recenter() {
        yawRefDeg = 0f
        val m = FloatArray(16)
        viewMatrix(m)
        yawRefDeg = yawPitchFromViewMatrix(m).first
    }

    companion object {
        /** Extracts (yawDeg, pitchDeg) from a column-major world->head view matrix. */
        fun yawPitchFromViewMatrix(m: FloatArray): Pair<Float, Float> {
            // Forward vector (0, 0, -1) in head space transformed back to scene space = m^T * (0, 0, -1)
            val fx = -m[2]
            val fy = -m[6]
            val fz = -m[10]
            val yaw = Math.toDegrees(atan2(fx.toDouble(), (-fz).toDouble())).toFloat()
            val pitch = Math.toDegrees(asin(fy.coerceIn(-1f, 1f).toDouble())).toFloat()
            return yaw to pitch
        }

        /**
         * Pure-Kotlin helper matching Android's `remapCoordinateSystem` for unit tests.
         * Columns of the remapping matrix are (newX, newY, newX × newY) expressed in old device coordinates.
         */
        fun remapRowMajor(inR: FloatArray, rotationDegCCW: Int, outR: FloatArray) {
            val m = when (rotationDegCCW) {
                90 -> floatArrayOf( // +X_new = -Y_old, +Y_new = +X_old
                    0f, 1f, 0f, 0f,
                    -1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f,
                )
                270 -> floatArrayOf( // +X_new = +Y_old, +Y_new = -X_old
                    0f, -1f, 0f, 0f,
                    1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f,
                )
                180 -> floatArrayOf(
                    -1f, 0f, 0f, 0f,
                    0f, -1f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f,
                )
                else -> floatArrayOf(
                    1f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f,
                )
            }
            for (row in 0..3) {
                for (col in 0..3) {
                    var sum = 0f
                    for (k in 0..3) sum += inR[row * 4 + k] * m[k * 4 + col]
                    outR[row * 4 + col] = sum
                }
            }
        }
    }
}
