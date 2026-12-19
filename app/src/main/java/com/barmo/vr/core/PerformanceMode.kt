package com.barmo.vr.core

import android.util.Size

/** Standard vs low-performance profiles tuned for Vivo Y28 5G (Dimensity 6020) thermals. */
enum class PerformanceMode(
    val cameraSize: Size,
    val analysisSize: Size,
    val handIntervalMs: Long,
    val windowFps: Int,
) {
    STANDARD(Size(1280, 720), Size(480, 360), 40L, 15),
    LOW(Size(640, 480), Size(320, 240), 100L, 8),
}
