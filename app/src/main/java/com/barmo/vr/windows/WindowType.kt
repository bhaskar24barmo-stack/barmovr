package com.barmo.vr.windows

enum class WindowType(val title: String, val w: Int, val h: Int) {
    DOCK("BARMO", 1180, 148),
    YOUTUBE("▶ YouTube", 1160, 680),
    LAUNCHER("Apps", 780, 560),
    BROWSER("Browser", 960, 620),
    KEYBOARD("Keyboard", 900, 360),
    WORKSPACES("Workspaces", 560, 460),
    SETTINGS("Settings", 680, 640),
    SCREEN("Phone screen", 640, 400),
}
