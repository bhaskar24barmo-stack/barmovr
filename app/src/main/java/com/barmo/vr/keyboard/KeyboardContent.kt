package com.barmo.vr.keyboard

import android.content.Context
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import com.barmo.vr.core.Ui
import com.barmo.vr.windows.WindowContent
import com.barmo.vr.windows.WindowManagerVR

/**
 * On-screen keyboard for VR. It types into whichever text field or web page was last focused
 * (tracked by the window manager), by dispatching real key events.
 */
class KeyboardContent(private val ctx: Context, private val wm: WindowManagerVR) : WindowContent() {
    private val root = Ui.col(ctx).apply { setPadding(10, 6, 10, 6) }
    override val view: View get() = root

    private var shift = false
    private val letterKeys = mutableListOf<Pair<Button, Char>>()
    private val hint = Ui.label(ctx, "Tap a text field first, then type here", 18f, Ui.MUTED)

    init {
        root.addView(hint, Ui.lp(Ui.MATCH, Ui.WRAP))
        val rows = listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
        rows.forEachIndexed { idx, chars ->
            val row = Ui.row(ctx)
            if (idx == 3) row.addView(Ui.button(ctx, "⇧", 28f) { toggleShift() }, Ui.lp(0, Ui.MATCH, 1.4f, 3))
            for (c in chars) {
                val b = Ui.button(ctx, c.toString(), 30f) { type(c) }
                if (c.isLetter()) letterKeys += b to c
                row.addView(b, Ui.lp(0, Ui.MATCH, 1f, 3))
            }
            if (idx == 3) row.addView(Ui.button(ctx, "⌫", 28f) { sendKey(KeyEvent.KEYCODE_DEL) }, Ui.lp(0, Ui.MATCH, 1.4f, 3))
            root.addView(row, Ui.lp(Ui.MATCH, 0, 1f))
        }
        val bottom = Ui.row(ctx)
        bottom.addView(Ui.button(ctx, ".", 30f) { sendText(".") }, Ui.lp(0, Ui.MATCH, 1f, 3))
        bottom.addView(Ui.button(ctx, "@", 30f) { sendText("@") }, Ui.lp(0, Ui.MATCH, 1f, 3))
        bottom.addView(Ui.button(ctx, "space", 26f) { sendText(" ") }, Ui.lp(0, Ui.MATCH, 5f, 3))
        bottom.addView(Ui.button(ctx, "/", 30f) { sendText("/") }, Ui.lp(0, Ui.MATCH, 1f, 3))
        bottom.addView(Ui.button(ctx, "⏎", 28f) { sendKey(KeyEvent.KEYCODE_ENTER) }, Ui.lp(0, Ui.MATCH, 1.6f, 3))
        root.addView(bottom, Ui.lp(Ui.MATCH, 0, 1f))
    }

    private fun toggleShift() {
        shift = !shift
        for ((b, c) in letterKeys) b.text = (if (shift) c.uppercaseChar() else c).toString()
    }

    private fun type(c: Char) {
        sendText((if (shift && c.isLetter()) c.uppercaseChar() else c).toString())
        if (shift) toggleShift()
    }

    private fun sendText(s: String) {
        val target = wm.keyTarget ?: run { hint.text = "No text field selected"; return }
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(s.toCharArray()) ?: return
        for (e in events) target.dispatchKeyEvent(e)
        hint.text = "Typing into ${target.javaClass.simpleName}"
    }

    private fun sendKey(code: Int) {
        val target = wm.keyTarget ?: run { hint.text = "No text field selected"; return }
        target.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        target.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
