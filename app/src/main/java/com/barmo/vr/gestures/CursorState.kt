package com.barmo.vr.gestures

/** Cursor shared between the interaction controller (main thread) and the GL renderer. */
class CursorState {
    @Volatile var ndcX = 0f
    @Volatile var ndcY = 0f
    @Volatile var dist = 2.5f
    @Volatile var visible = false
    @Volatile var progress = 0f   // gaze-dwell progress 0..1
    @Volatile var pressed = false
    @Volatile var hovering = false
}
