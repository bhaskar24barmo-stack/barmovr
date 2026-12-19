package com.barmo.vr.core

import android.util.Size

/** Standard vs low-performance profiles. */
enum class PerformanceMode(
    val cameraSize: Size,
    val analysisSize: Size,
    val handIntervalMs: Long,
    val windowFps: Int,
) {
    STANDARD(Size(1920, 1080), Size(640, 480), 33L, 15),
    LOW(Size(640, 480), Size(320, 240), 100L, 8),
}
