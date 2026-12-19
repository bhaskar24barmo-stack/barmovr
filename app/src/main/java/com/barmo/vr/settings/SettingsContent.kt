package com.barmo.vr.settings

import android.content.Context
import android.view.View
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.barmo.vr.core.Ui
import com.barmo.vr.windows.HostActions
import com.barmo.vr.windows.WindowContent
import kotlin.math.roundToInt

class SettingsContent(
    private val ctx: Context,
    private val s: BarmoSettings,
    private val actions: HostActions,
) : WindowContent() {
    private val root = ScrollView(ctx)
    override val view: View get() = root
    private val col = Ui.col(ctx).apply { setPadding(14, 10, 14, 10) }

    init {
        root.addView(col)
        col.addView(Ui.label(ctx, actions.capabilitiesSummary(), 17f, Ui.MUTED), Ui.lp(Ui.MATCH, Ui.WRAP, 0f, 2))

        toggle("Camera rotation: ", { "${s.cameraRotation}°" }) { s.cameraRotation = (s.cameraRotation + 90) % 360 }
        slider("Camera tilt trim", -15f, 15f, 0.5f, { s.cameraTiltDeg }, { s.cameraTiltDeg = it }) { "%+.1f°".format(it) }
        slider("Camera clarity", 0f, 1f, 0.05f, { s.cameraSharpness }, { s.cameraSharpness = it }) { "%.0f%%".format(it * 100f) }

        slider("Interface distance", 1f, 5f, 0.1f, { s.distanceM }, { s.distanceM = it }) { "%.1f m".format(it) }
        slider("Interface size", 0.6f, 1.6f, 0.05f, { s.sizeScale }, { s.sizeScale = it }) { "%.2fx".format(it) }
        slider("Eye spacing (IPD)", 50f, 75f, 1f, { s.ipdMm }, { s.ipdMm = it }) { "${it.roundToInt()} mm" }
        slider("Lens correction", 0f, 0.5f, 0.01f, { s.lensK }, { s.lensK = it }) { "%.2f".format(it) }

        toggle("Performance: ", { if (s.lowPerformance) "Low" else "Standard" }) {
            s.lowPerformance = !s.lowPerformance
            actions.applyPerformance()
        }
        toggle("Hand tracking: ", { if (s.handTracking) "On" else "Off" }) {
            s.handTracking = !s.handTracking
            actions.applyHandTracking()
        }
        toggle("Gaze click (look 1.5s): ", { if (s.gazeDwell) "On" else "Off" }) { s.gazeDwell = !s.gazeDwell }
        col.addView(Ui.button(ctx, "Recenter / calibrate (look straight ahead)", 22f) { actions.recenter() }, Ui.lp(Ui.MATCH, 54, 0f, 3))
        col.addView(Ui.button(ctx, "Retry camera", 22f) { actions.retryCamera() }, Ui.lp(Ui.MATCH, 54, 0f, 3))
    }

    private fun slider(
        name: String, lo: Float, hi: Float, step: Float,
        get: () -> Float, set: (Float) -> Unit, fmt: (Float) -> String,
    ) {
        val label = Ui.label(ctx, "$name: ${fmt(get())}", 21f)
        val bar = SeekBar(ctx).apply {
            this.max = ((hi - lo) / step).roundToInt()
            progress = ((get() - lo) / step).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    val v = lo + p * step
                    set(v)
                    label.text = "$name: ${fmt(v)}"
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        col.addView(label, Ui.lp(Ui.MATCH, Ui.WRAP, 0f, 2))
        col.addView(bar, Ui.lp(Ui.MATCH, 46, 0f, 2))
    }

    private fun toggle(prefix: String, value: () -> String, onClick: () -> Unit) {
        lateinit var b: TextView
        b = Ui.button(ctx, prefix + value(), 22f) {
            onClick()
            b.text = prefix + value()
        }
        col.addView(b, Ui.lp(Ui.MATCH, 54, 0f, 3))
    }
}
