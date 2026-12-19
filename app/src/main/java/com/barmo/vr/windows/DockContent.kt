package com.barmo.vr.windows

import android.content.Context
import android.view.View
import com.barmo.vr.core.Ui

/** Main BARMO menu: open windows, switch 2D/VR, recenter. */
class DockContent(ctx: Context, wm: WindowManagerVR, actions: HostActions) : WindowContent() {
    private val row = Ui.row(ctx).apply { setPadding(8, 6, 8, 6) }
    override val view: View get() = row

    init {
        fun add(label: String, onClick: () -> Unit) {
            row.addView(Ui.button(ctx, label, 23f, onClick), Ui.lp(0, Ui.MATCH, 1f, 4))
        }
        add("Apps") { wm.open(WindowType.LAUNCHER) }
        add("Browser") { wm.open(WindowType.BROWSER) }
        add("Keys") { wm.toggle(WindowType.KEYBOARD) }
        add("Spaces") { wm.open(WindowType.WORKSPACES) }
        add("Screen") { actions.requestScreenCapture() }
        add("Settings") { wm.open(WindowType.SETTINGS) }
        add("Recenter") { actions.recenter() }
        add("VR/2D") { actions.toggleVr() }
    }
}
