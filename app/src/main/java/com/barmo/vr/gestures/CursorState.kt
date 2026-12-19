package com.barmo.vr.gestures

/** Cursor and 21-point cyber-glove hand state shared between InteractionController and renderers. */
class CursorState {
    @Volatile var ndcX = 0f
    @Volatile var ndcY = 0f
    @Volatile var dist = 2.5f
    @Volatile var visible = false
    @Volatile var progress = 0f   // gaze-dwell progress 0..1
    @Volatile var pressed = false
    @Volatile var hovering = false

    // 21-landmark cyber-glove skeleton in eye/screen-normalized (0..1) coordinates: [x0, y0, x1, y1, ...]
    @Volatile var handVisible = false
    val handPts = FloatArray(42)
    @Volatile var palmCharge = 0f // 0..1 open-palm hold progress
    @Volatile var thumbX = 0.5f
    @Volatile var thumbY = 0.5f
    @Volatile var indexX = 0.5f
    @Volatile var indexY = 0.5f
    @Volatile var pinchBurstMs = 0L

    companion object {
        /** MediaPipe 21-landmark bone pairs for full glove-like hand rendering. */
        val BONES = arrayOf(
            // Thumb
            0 to 1, 1 to 2, 2 to 3, 3 to 4,
            // Index
            0 to 5, 5 to 6, 6 to 7, 7 to 8,
            // Middle
            0 to 9, 9 to 10, 10 to 11, 11 to 12,
            // Ring
            0 to 13, 13 to 14, 14 to 15, 15 to 16,
            // Pinky
            0 to 17, 17 to 18, 18 to 19, 19 to 20,
            // Palm knuckle bridge
            5 to 9, 9 to 13, 13 to 17,
        )
    }
}
