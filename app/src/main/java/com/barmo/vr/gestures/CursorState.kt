package com.barmo.vr.gestures

/** Cursor and hand visual-effect state shared between interaction controller and GL renderer. */
class CursorState {
    @Volatile var ndcX = 0f
    @Volatile var ndcY = 0f
    @Volatile var dist = 2.5f
    @Volatile var visible = false
    @Volatile var progress = 0f   // gaze-dwell progress 0..1
    @Volatile var pressed = false
    @Volatile var hovering = false

    // Thumb & index positions (in eye-normalized 0..1) + pinch pulse timestamp for cool VR hand effects
    @Volatile var handVisible = false
    @Volatile var thumbX = 0.5f
    @Volatile var thumbY = 0.5f
    @Volatile var indexX = 0.5f
    @Volatile var indexY = 0.5f
    @Volatile var pinchBurstMs = 0L
}
