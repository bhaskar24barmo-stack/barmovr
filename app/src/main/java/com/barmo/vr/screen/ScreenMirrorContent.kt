package com.barmo.vr.screen

import android.content.Context
import android.view.View
import android.widget.ImageView
import com.barmo.vr.core.Ui
import com.barmo.vr.windows.HostActions
import com.barmo.vr.windows.WindowContent

/** View-only mirror of the phone screen (via the official MediaProjection consent flow). */
class ScreenMirrorContent(private val ctx: Context, private val actions: HostActions) : WindowContent() {
    private val root = Ui.col(ctx)
    override val view: View get() = root
    private val image = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(0xFF000000.toInt()) }
    private val status = Ui.label(ctx, "Waiting for screen capture…", 20f, Ui.MUTED)

    init {
        root.addView(status, Ui.lp(Ui.MATCH, Ui.WRAP, 0f, 4))
        root.addView(image, Ui.lp(Ui.MATCH, 0, 1f))
        root.addView(Ui.button(ctx, "Stop mirroring", 22f) { actions.stopScreenCapture() }, Ui.lp(Ui.MATCH, 52, 0f, 3))
        ScreenCaptureService.frameListener = { bmp ->
            image.setImageBitmap(bmp)
            status.text = "Mirroring your screen (view-only)"
        }
    }

    override fun onClose() {
        ScreenCaptureService.frameListener = null
    }
}
