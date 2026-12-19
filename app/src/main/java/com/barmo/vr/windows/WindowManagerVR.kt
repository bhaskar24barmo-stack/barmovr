package com.barmo.vr.windows

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.barmo.vr.browser.BrowserContent
import com.barmo.vr.core.AppServices
import com.barmo.vr.core.Ui
import com.barmo.vr.keyboard.KeyboardContent
import com.barmo.vr.launcher.LauncherContent
import com.barmo.vr.screen.ScreenMirrorContent
import com.barmo.vr.settings.SettingsContent
import com.barmo.vr.workspace.WorkspaceManager
import com.barmo.vr.workspace.WorkspacesContent
import java.util.concurrent.CopyOnWriteArrayList

/** Creates, positions, stacks and closes virtual windows for both 2D and VR modes. */
class WindowManagerVR(
    private val ctx: Context,
    private val host: FrameLayout,
    val services: AppServices,
    private val actions: HostActions,
) {
    val windows = CopyOnWriteArrayList<VrWindow>()
    var vrMode = false
        private set
    @Volatile var keyTarget: View? = null
    val workspaces: WorkspaceManager by lazy { WorkspaceManager(services, this) }

    private var nextId = 1
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMs = 66L
    private val yawSlots = floatArrayOf(0f, -40f, 40f, -80f, 80f, -120f, 120f)

    private val painter = object : Runnable {
        override fun run() {
            if (!vrMode) return
            for (w in windows) w.paint()
            handler.postDelayed(this, intervalMs)
        }
    }

    init {
        host.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            if (newFocus is EditText || newFocus is WebView) keyTarget = newFocus
        }
    }

    fun open(
        type: WindowType,
        arg: String = "",
        yaw: Float? = null,
        pitch: Float? = null,
        px: Float? = null,
        py: Float? = null,
    ): VrWindow? {
        if (type != WindowType.BROWSER) {
            windows.firstOrNull { it.type == type }?.let { front(it); return it }
        }
        if (windows.size >= MAX_WINDOWS) return null

        val content = createContent(type, arg)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.BG, 18f, Ui.ACCENT)
        }
        val titleBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 0, 6, 0)
            background = Ui.rounded(Ui.BG_LIGHT, 18f)
        }
        val titleView = Ui.label(ctx, type.title, 24f, Ui.ACCENT, true).apply { maxLines = 1 }
        titleBar.addView(titleView, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { gravity = Gravity.CENTER_VERTICAL })

        var created: VrWindow? = null
        val closeBtn = Ui.label(ctx, "  ✕  ", 30f).apply {
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { created?.let { close(it) } }
        }
        titleBar.addView(closeBtn, LinearLayout.LayoutParams(CLOSE_W, Ui.MATCH))
        root.addView(titleBar, LinearLayout.LayoutParams(Ui.MATCH, TITLE_H))
        root.addView(content.view, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))

        val win = VrWindow(nextId++, type, content, root, titleView, type.w, type.h)
        created = win
        content.onTitle = { t -> titleView.text = t }

        // Placement
        val slot = windows.count { it.type != WindowType.DOCK && it.type != WindowType.KEYBOARD }
        val dm = ctx.resources.displayMetrics
        when (type) {
            WindowType.DOCK -> { win.yaw = 0f; win.pitch = -34f; win.x = (dm.widthPixels - type.w) / 2f; win.y = dm.heightPixels - type.h - 10f }
            WindowType.KEYBOARD -> { win.yaw = 0f; win.pitch = -26f; win.x = (dm.widthPixels - type.w) / 2f; win.y = dm.heightPixels - type.h - 150f }
            else -> { win.yaw = yawSlots[slot % yawSlots.size]; win.pitch = 0f; win.x = 30f + slot * 50f; win.y = 20f + slot * 40f }
        }
        yaw?.let { win.yaw = it }
        pitch?.let { win.pitch = it }
        px?.let { win.x = it }
        py?.let { win.y = it }

        // 2D drag by title bar (also used by synthetic hand events in 2D mode)
        var dx = 0f
        var dy = 0f
        titleBar.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = root.translationX - ev.rawX; dy = root.translationY - ev.rawY; front(win) }
                MotionEvent.ACTION_MOVE -> if (!vrMode) {
                    win.x = ev.rawX + dx; win.y = ev.rawY + dy
                    root.translationX = win.x; root.translationY = win.y
                }
            }
            true
        }

        windows.add(win)
        host.addView(root, FrameLayout.LayoutParams(type.w, type.h, Gravity.TOP or Gravity.START))
        applyPosition(win)
        return win
    }

    private fun createContent(type: WindowType, arg: String): WindowContent = when (type) {
        WindowType.DOCK -> DockContent(ctx, this, actions)
        WindowType.LAUNCHER -> LauncherContent(ctx, services)
        WindowType.BROWSER -> BrowserContent(ctx, arg.ifEmpty { "https://www.google.com" })
        WindowType.KEYBOARD -> KeyboardContent(ctx, this)
        WindowType.WORKSPACES -> WorkspacesContent(ctx, this)
        WindowType.SETTINGS -> SettingsContent(ctx, services.settings, actions)
        WindowType.SCREEN -> ScreenMirrorContent(ctx, actions)
    }

    fun close(win: VrWindow) {
        if (!windows.remove(win)) return
        host.removeView(win.root)
        win.content.onClose()
    }

    fun closeAllExcept(vararg keep: WindowType) {
        for (w in windows.toList()) if (w.type !in keep) close(w)
    }

    fun front(win: VrWindow) {
        if (windows.lastOrNull() !== win) {
            windows.remove(win)
            windows.add(win)
        }
        win.root.bringToFront()
    }

    fun toggle(type: WindowType) {
        val existing = windows.firstOrNull { it.type == type }
        if (existing != null) close(existing) else open(type)
    }

    fun setVrMode(on: Boolean, lowPerf: Boolean) {
        vrMode = on
        intervalMs = if (lowPerf) 125L else 66L
        host.alpha = if (on) 0f else 1f
        for (w in windows) applyPosition(w)
        handler.removeCallbacks(painter)
        if (on) handler.post(painter)
    }

    private fun applyPosition(w: VrWindow) {
        w.root.translationX = if (vrMode) 0f else w.x
        w.root.translationY = if (vrMode) 0f else w.y
    }

    fun pauseAll() {
        handler.removeCallbacks(painter)
        for (w in windows) w.content.onPause()
    }

    fun resumeAll() {
        for (w in windows) w.content.onResume()
        if (vrMode) { handler.removeCallbacks(painter); handler.post(painter) }
    }

    fun destroy() {
        handler.removeCallbacks(painter)
        for (w in windows.toList()) close(w)
    }

    companion object {
        const val TITLE_H = 56
        const val CLOSE_W = 110
        const val MAX_WINDOWS = 8
    }
}
