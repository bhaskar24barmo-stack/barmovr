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

/** Creates, positions, stacks, resizes, pins and closes virtual windows for both 2D and VR modes. */
class WindowManagerVR(
    private val ctx: Context,
    private val host: FrameLayout,
    val services: AppServices,
    private val actions: HostActions,
    private val lookYawPitchProvider: () -> Pair<Float, Float> = { 0f to 0f },
) {
    val windows = CopyOnWriteArrayList<VrWindow>()
    var vrMode = false
        private set
    @Volatile var keyTarget: View? = null
    @Volatile var thermalMultiplier = 1f
    val workspaces: WorkspaceManager by lazy { WorkspaceManager(services, this) }

    private var nextId = 1
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMs = 66L
    private val yawOffsets = floatArrayOf(0f, -34f, 34f, -68f, 68f, -102f, 102f)

    private val painter = object : Runnable {
        override fun run() {
            if (!vrMode) return
            for (w in windows) w.paint()
            val delay = (intervalMs * thermalMultiplier).toLong().coerceAtLeast(33L)
            handler.postDelayed(this, delay)
        }
    }

    init {
        host.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            updateKeyTarget(newFocus)
        }
    }

    fun updateKeyTarget(newFocus: View?) {
        if (newFocus is EditText || newFocus is WebView) keyTarget = newFocus
    }

    fun open(
        type: WindowType,
        arg: String = "",
        yaw: Float? = null,
        pitch: Float? = null,
        px: Float? = null,
        py: Float? = null,
        sizeFactor: Float? = null,
        distFactor: Float? = null,
        pinned: Boolean? = null,
    ): VrWindow? {
        if (type != WindowType.BROWSER && type != WindowType.YOUTUBE) {
            windows.firstOrNull { it.type == type }?.let { front(it); return it }
        }
        if (windows.size >= MAX_WINDOWS) return null

        val isYt = type == WindowType.YOUTUBE
        val content = createContent(type, arg)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.glassPanel(20f, if (isYt) Ui.YT_RED else Ui.ACCENT_SOFT)
        }
        val titleBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 0, 6, 0)
            background = Ui.rounded(if (isYt) Ui.YT_BG else Ui.BG_LIGHT, 20f, if (isYt) Ui.YT_RED else Ui.ACCENT_SOFT)
        }
        val titleView = Ui.label(ctx, type.title, 24f, if (isYt) Ui.YT_RED else Ui.ACCENT, true).apply { maxLines = 1 }
        titleBar.addView(titleView, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).apply { gravity = Gravity.CENTER_VERTICAL })

        var created: VrWindow? = null
        val nearBtn = if (type != WindowType.DOCK) {
            Ui.label(ctx, " − ", 26f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener {
                    created?.let { w -> w.distFactor = (w.distFactor - 0.15f).coerceIn(0.55f, 2.0f) }
                }
            }.also { titleBar.addView(it, LinearLayout.LayoutParams(DEPTH_W, Ui.MATCH)) }
        } else null
        val farBtn = if (type != WindowType.DOCK) {
            Ui.label(ctx, " + ", 26f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener {
                    created?.let { w -> w.distFactor = (w.distFactor + 0.15f).coerceIn(0.55f, 2.0f) }
                }
            }.also { titleBar.addView(it, LinearLayout.LayoutParams(DEPTH_W, Ui.MATCH)) }
        } else null
        var followBtnRef: android.widget.TextView? = null
        var pinBtnRef: android.widget.TextView? = null
        if (type != WindowType.DOCK) {
            followBtnRef = Ui.label(ctx, " Place ", 20f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener {
                    created?.let { w ->
                        w.following = !w.following
                        if (w.following) w.pinned = false
                        w.setFollowUi(this)
                        w.setPinUi(pinBtnRef)
                    }
                }
            }.also { titleBar.addView(it, LinearLayout.LayoutParams(FOLLOW_W, Ui.MATCH)) }
        }
        val pinBtn = if (type != WindowType.DOCK) {
            Ui.label(ctx, " [ ] ", 22f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener {
                    created?.let { w ->
                        w.pinned = !w.pinned
                        if (w.pinned) w.following = false
                        w.setPinUi(this)
                        w.setFollowUi(followBtnRef)
                    }
                }
            }.also {
                pinBtnRef = it
                titleBar.addView(it, LinearLayout.LayoutParams(PIN_W, Ui.MATCH))
            }
        } else null

        val closeBtn = Ui.label(ctx, "  ✕  ", 30f).apply {
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { created?.let { close(it) } }
        }
        titleBar.addView(closeBtn, LinearLayout.LayoutParams(CLOSE_W, Ui.MATCH))
        root.addView(titleBar, LinearLayout.LayoutParams(Ui.MATCH, TITLE_H))

        // Add content and (for resizable windows) a thin footer bar with a corner resize grip.
        root.addView(content.view, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        if (type != WindowType.DOCK) {
            val gripRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(12, 0, 10, 0)
            }
            gripRow.addView(Ui.label(ctx, "◢", 20f, Ui.MUTED))
            root.addView(gripRow, LinearLayout.LayoutParams(Ui.MATCH, RESIZE_H))
        }

        val win = VrWindow(
            id = nextId++,
            type = type,
            content = content,
            root = root,
            titleView = titleView,
            widthPx = type.w,
            heightPx = type.h,
            prefersHardwareSurface = (type == WindowType.BROWSER || type == WindowType.YOUTUBE),
        )
        if (isYt) win.sizeFactor = 1.18f
        created = win
        content.onTitle = { t -> titleView.text = t }

        // Placement: spawn in the user's current look direction in VR mode.
        val slot = windows.count { it.type != WindowType.DOCK && it.type != WindowType.KEYBOARD }
        val (lookYaw, lookPitch) = if (vrMode) lookYawPitchProvider() else (0f to 0f)
        val dm = ctx.resources.displayMetrics
        when (type) {
            WindowType.DOCK -> {
                win.yaw = lookYaw
                win.pitch = (lookPitch - 30f).coerceIn(-65f, 20f)
                win.x = (dm.widthPixels - type.w) / 2f
                win.y = dm.heightPixels - type.h - 10f
            }
            WindowType.KEYBOARD -> {
                win.yaw = lookYaw
                win.pitch = (lookPitch - 22f).coerceIn(-65f, 20f)
                win.x = (dm.widthPixels - type.w) / 2f
                win.y = dm.heightPixels - type.h - 150f
            }
            else -> {
                win.yaw = lookYaw + yawOffsets[slot % yawOffsets.size]
                win.pitch = lookPitch.coerceIn(-45f, 45f)
                win.x = 30f + slot * 50f
                win.y = 20f + slot * 40f
            }
        }
        yaw?.let { win.yaw = it }
        pitch?.let { win.pitch = it }
        px?.let { win.x = it }
        py?.let { win.y = it }
        sizeFactor?.let { win.sizeFactor = it.coerceIn(0.55f, 1.8f) }
        distFactor?.let { win.distFactor = it.coerceIn(0.6f, 2.0f) }
        pinned?.let { win.pinned = it }
        win.setPinUi(pinBtn)
        win.setFollowUi(followBtnRef)

        // 2D drag by title bar (also used by synthetic hand events in 2D mode)
        var dx = 0f
        var dy = 0f
        titleBar.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = root.translationX - ev.rawX; dy = root.translationY - ev.rawY; front(win) }
                MotionEvent.ACTION_MOVE -> if (!vrMode && !win.pinned) {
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
        WindowType.YOUTUBE -> BrowserContent(ctx, arg.ifEmpty { "https://m.youtube.com" })
        WindowType.LAUNCHER -> LauncherContent(ctx, services)
        WindowType.BROWSER -> BrowserContent(ctx, arg.ifEmpty { "https://www.google.com" })
        WindowType.KEYBOARD -> KeyboardContent(ctx, this)
        WindowType.WORKSPACES -> WorkspacesContent(ctx, this)
        WindowType.SETTINGS -> SettingsContent(ctx, services.settings, actions)
        WindowType.SCREEN -> ScreenMirrorContent(ctx, actions)
    }

    fun close(win: VrWindow) {
        if (!windows.remove(win)) return
        win.releaseHardware()
        (win.root.parent as? FrameLayout)?.removeView(win.root)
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
        if (!win.hwActive) win.root.bringToFront()
    }

    fun toggle(type: WindowType) {
        val existing = windows.firstOrNull { it.type == type }
        if (existing != null) close(existing) else open(type)
    }

    fun setVrMode(on: Boolean, lowPerf: Boolean) {
        vrMode = on
        intervalMs = if (lowPerf) 125L else 66L
        host.alpha = if (on) 0f else 1f
        if (!on) {
            for (w in windows) w.detachHardwareSurface()
        } else {
            for (w in windows) {
                if (w.prefersHardwareSurface && !w.hwActive && w.hwSurface != null) {
                    w.attachHardwareSurface(w.hwSurface) { updateKeyTarget(it) }
                }
            }
        }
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
        for (w in windows) {
            if (w.hwActive) w.detachHardwareSurface()
            w.content.onPause()
        }
    }

    fun resumeAll() {
        for (w in windows) w.content.onResume()
        if (vrMode) { handler.removeCallbacks(painter); handler.post(painter) }
    }

    fun updateFollowWindows() {
        if (!vrMode) return
        val (lookYaw, lookPitch) = lookYawPitchProvider()
        for (w in windows) {
            if (!w.following || w.pinned) continue
            var dy = lookYaw - w.yaw
            while (dy > 180f) dy -= 360f
            while (dy < -180f) dy += 360f
            w.yaw += dy * 0.14f
            w.pitch += (lookPitch.coerceIn(-45f, 45f) - w.pitch) * 0.14f
        }
    }

    fun destroy() {
        handler.removeCallbacks(painter)
        for (w in windows.toList()) close(w)
    }

    companion object {
        const val TITLE_H = 56
        const val CLOSE_W = 110
        const val PIN_W = 86
        const val FOLLOW_W = 96
        const val DEPTH_W = 54
        const val RESIZE_H = 30
        const val RESIZE_W = 72
        const val MAX_WINDOWS = 8
    }
}
