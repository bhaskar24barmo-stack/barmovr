package com.barmo.vr.core

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager

/**
 * Runtime detection of what this phone actually has. Nothing is assumed:
 * a missing gyroscope simply means VR head tracking falls back to touch/other sensors later.
 */
data class DeviceCapabilities(
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val totalRamMb: Long,
    val hasRearCamera: Boolean,
    val hasGyroscope: Boolean,
    val hasRotationVector: Boolean,
    val hasAccelerometer: Boolean,
    val thermalStatus: Int?,
) {
    fun summary(): String = buildString {
        append("$model • Android $androidRelease (API $sdkInt)\n")
        append("RAM ${totalRamMb} MB\n")
        append("Camera: ${yn(hasRearCamera)}  Gyro: ${yn(hasGyroscope)}\n")
        append("RotVec: ${yn(hasRotationVector)}  Accel: ${yn(hasAccelerometer)}")
        thermalStatus?.let { append("\nThermal: ${thermalLabel(it)}") }
    }

    companion object {
        fun detect(context: Context): DeviceCapabilities {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
            } else null

            return DeviceCapabilities(
                model = "${Build.MANUFACTURER} ${Build.MODEL}",
                androidRelease = Build.VERSION.RELEASE,
                sdkInt = Build.VERSION.SDK_INT,
                totalRamMb = mem.totalMem / (1024 * 1024),
                hasRearCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA),
                hasGyroscope = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null,
                hasRotationVector = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null,
                hasAccelerometer = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null,
                thermalStatus = thermal,
            )
        }

        private fun yn(b: Boolean) = if (b) "yes" else "NO"

        private fun thermalLabel(s: Int) = when (s) {
            PowerManager.THERMAL_STATUS_NONE -> "normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "light"
            PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "severe"
            else -> "critical ($s)"
        }
    }
}
