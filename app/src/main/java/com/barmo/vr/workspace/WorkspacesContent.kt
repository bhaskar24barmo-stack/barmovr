package com.barmo.vr.workspace

import android.content.Context
import android.text.format.DateFormat
import android.view.View
import android.widget.ScrollView
import com.barmo.vr.core.Ui
import com.barmo.vr.windows.WindowContent
import com.barmo.vr.windows.WindowManagerVR
import java.util.Date

class WorkspacesContent(private val ctx: Context, private val wm: WindowManagerVR) : WindowContent() {
    private val root = Ui.col(ctx).apply { setPadding(10, 8, 10, 8) }
    override val view: View get() = root
    private val list = Ui.col(ctx)

    init {
        root.addView(Ui.button(ctx, "Save current layout", 24f) {
            val name = "Workspace " + DateFormat.format("MMM d HH:mm", Date())
            wm.workspaces.save(name) { refresh() }
        }, Ui.lp(Ui.MATCH, 60, 0f, 2))
        val scroll = ScrollView(ctx)
        scroll.addView(list)
        root.addView(scroll, Ui.lp(Ui.MATCH, 0, 1f))
        refresh()
    }

    private fun refresh() {
        wm.workspaces.list { items ->
            list.removeAllViews()
            if (items.isEmpty()) list.addView(Ui.label(ctx, "No saved workspaces yet", 22f, Ui.MUTED))
            for (w in items) {
                val row = Ui.row(ctx).apply { background = Ui.rounded(Ui.BG_LIGHT, 10f); setPadding(10, 6, 10, 6) }
                row.addView(Ui.label(ctx, w.name, 22f), Ui.lp(0, Ui.WRAP, 1f))
                row.addView(Ui.button(ctx, "Load", 22f) { wm.workspaces.restore(w) }, Ui.lp(Ui.WRAP, 52, 0f, 3))
                row.addView(Ui.button(ctx, "✕", 22f) { wm.workspaces.delete(w.id) { refresh() } }, Ui.lp(Ui.WRAP, 52, 0f, 3))
                list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP, 0f, 3))
            }
        }
    }
}
