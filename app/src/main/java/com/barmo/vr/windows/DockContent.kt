package com.barmo.vr.windows

import android.content.Context
import android.view.View
import com.barmo.vr.core.Ui

/** Main BARMO menu: dedicated YouTube cinema window, Gmail, Browser, Apps, tools, VR/2D. */
class DockContent(ctx: Context, wm: WindowManagerVR, actions: HostActions) : WindowContent() {
    private val row = Ui.row(ctx).apply { setPadding(8, 6, 8, 6) }
    override val view: View get() = row

    init {
        fun add(label: String, fill: Int = Ui.BG_LIGHT, stroke: Int = Ui.ACCENT_SOFT, onClick: () -> Unit) {
            row.addView(Ui.button(ctx, label, 21f, fill, stroke, onClick), Ui.lp(0, Ui.MATCH, 1f, 3))
        }
        add("▶ YouTube", Ui.YT_BG, Ui.YT_RED) { wm.open(WindowType.YOUTUBE, "https://m.youtube.com") }
        add("✉ Gmail") { wm.open(WindowType.BROWSER, "https://mail.google.com") }
        add("Apps") { wm.open(WindowType.LAUNCHER) }
        add("Browser") { wm.open(WindowType.BROWSER) }
        add("Keys") { wm.toggle(WindowType.KEYBOARD) }
        add("Spaces") { wm.open(WindowType.WORKSPACES) }
        add("Screen") { actions.requestScreenCapture() }
        add("Settings") { wm.open(WindowType.SETTINGS) }
        add("Cam ↻") { actions.rotateCamera() }
        add("Recenter") { actions.recenter() }
        add("VR/2D") { actions.toggleVr() }
    }
}
