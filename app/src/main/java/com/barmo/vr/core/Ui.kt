package com.barmo.vr.core

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Glassmorphic programmatic UI kit. Raw pixel sizes keep 2D and VR layouts identical. */
object Ui {
    val BG = 0xB80E1826.toInt()          // Frosted dark glass
    val BG_LIGHT = 0xCC1B2B3F.toInt()    // Glass header / button fill
    val ACCENT = 0xFF6AE2FF.toInt()      // Crisp cyan-ice rim
    val ACCENT_SOFT = 0x8858C8F6.toInt()
    val YT_RED = 0xFFFF3D57.toInt()      // YouTube coral-red accent
    val YT_BG = 0xCC3B131D.toInt()
    val TEXT = 0xFFFFFFFF.toInt()
    val MUTED = 0xFFB0C4D8.toInt()
    val FIELD = 0xCC09111B.toInt()

    fun rounded(color: Int, radius: Float = 16f, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
            if (stroke != 0) setStroke(2, stroke)
        }

    fun glassPanel(radius: Float = 20f, strokeColor: Int = ACCENT_SOFT): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xD4182B42.toInt(), 0xB80A121E.toInt()),
        ).apply {
            cornerRadius = radius
            setStroke(2, strokeColor)
        }

    fun label(ctx: Context, s: String, size: Float = 24f, color: Int = TEXT, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun button(
        ctx: Context,
        s: String,
        size: Float = 24f,
        fillColor: Int = BG_LIGHT,
        strokeColor: Int = ACCENT_SOFT,
        onClick: () -> Unit,
    ): Button =
        Button(ctx).apply {
            text = s
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            setTextColor(TEXT)
            background = rounded(fillColor, 14f, strokeColor)
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(18, 8, 18, 8)
            setOnClickListener { onClick() }
        }

    fun button(ctx: Context, s: String, size: Float = 24f, onClick: () -> Unit): Button =
        button(ctx, s, size, BG_LIGHT, ACCENT_SOFT, onClick)

    fun edit(ctx: Context, hint: String): EditText =
        EditText(ctx).apply {
            this.hint = hint
            setHintTextColor(MUTED)
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f)
            background = rounded(FIELD, 12f, ACCENT_SOFT)
            setPadding(14, 8, 14, 8)
            setSingleLine()
            setShowSoftInputOnFocus(false) // our own virtual keyboard is used instead
        }

    fun row(ctx: Context): LinearLayout =
        LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun col(ctx: Context): LinearLayout =
        LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    fun lp(w: Int, h: Int, weight: Float = 0f, margin: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(margin, margin, margin, margin) }

    const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
}
