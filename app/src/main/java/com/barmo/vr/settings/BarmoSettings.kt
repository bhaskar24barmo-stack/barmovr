package com.barmo.vr.settings

import android.content.Context

/** User settings persisted in SharedPreferences. */
class BarmoSettings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("barmo_settings", Context.MODE_PRIVATE)

    var distanceM: Float
        get() = sp.getFloat("distance", 2.5f)
        set(v) = sp.edit().putFloat("distance", v).apply()

    var sizeScale: Float
        get() = sp.getFloat("size", 1.0f)
        set(v) = sp.edit().putFloat("size", v).apply()

    var ipdMm: Float
        get() = sp.getFloat("ipd", 63f)
        set(v) = sp.edit().putFloat("ipd", v).apply()

    /** Barrel-distortion strength that compensates for simple plastic lenses. 0 = off. */
    var lensK: Float
        get() = sp.getFloat("lensK", 0.20f)
        set(v) = sp.edit().putFloat("lensK", v).apply()

    var lowPerformance: Boolean
        get() = sp.getBoolean("low", false)
        set(v) = sp.edit().putBoolean("low", v).apply()

    var cameraRotation: Int
        get() = sp.getInt("camRot", 0)
        set(v) = sp.edit().putInt("camRot", v).apply()

    var handTracking: Boolean
        get() = sp.getBoolean("hand", true)
        set(v) = sp.edit().putBoolean("hand", v).apply()

    var gazeDwell: Boolean
        get() = sp.getBoolean("gaze", true)
        set(v) = sp.edit().putBoolean("gaze", v).apply()

    var vrMode: Boolean
        get() = sp.getBoolean("vr", false)
        set(v) = sp.edit().putBoolean("vr", v).apply()
}
