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

/** Tiny programmatic UI kit. All sizes are in raw pixels so windows look the same in 2D and VR mode. */
object Ui {
    val BG = 0xF0141C26.toInt()
    val BG_LIGHT = 0xFF223040.toInt()
    val ACCENT = 0xFF4FC3F7.toInt()
    val TEXT = 0xFFFFFFFF.toInt()
    val MUTED = 0xFFA0AEC0.toInt()
    val FIELD = 0xFF0C1218.toInt()

    fun rounded(color: Int, radius: Float = 14f, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
            if (stroke != 0) setStroke(2, stroke)
        }

    fun label(ctx: Context, s: String, size: Float = 24f, color: Int = TEXT, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun button(ctx: Context, s: String, size: Float = 24f, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = s
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            setTextColor(TEXT)
            background = rounded(BG_LIGHT, 12f, ACCENT)
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(18, 8, 18, 8)
            setOnClickListener { onClick() }
        }

    fun edit(ctx: Context, hint: String): EditText =
        EditText(ctx).apply {
            this.hint = hint
            setHintTextColor(MUTED)
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f)
            background = rounded(FIELD, 10f, MUTED)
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
