package com.allient.folio

import android.app.Activity
import androidx.compose.ui.graphics.toArgb
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Hidden diagnostic (About → long press on the version): lists the pen events that reach Folio — the tool, the
 * pressed buttons (`MotionEvent.buttonState`) while touching or hovering, and keys (`KEYCODE_STYLUS_BUTTON_*`,
 * page keys) sent while the pen is away — so a person can show which pen buttons Folio could use on their device.
 */
class PenButtonTestActivity : Activity() {
    private val lines = ArrayDeque<String>()
    private lateinit var log: TextView
    private lateinit var current: TextView
    private var lastButtons = -1
    private var lastTool = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        current = TextView(this).apply { textSize = 16f; setTextColor(INK); typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(12), 0, dp(12)) }
        log = TextView(this).apply { textSize = 13f; setTextColor(INK); typeface = Typeface.MONOSPACE; gravity = Gravity.TOP }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; fitsSystemWindows = true
            setBackgroundColor(CREAM); setPadding(dp(20), dp(16), dp(20), dp(16))
            addView(TextView(context).apply { setText(R.string.pen_test_title); textSize = 22f; setTextColor(INK); typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(context).apply { setText(R.string.pen_test_help); textSize = 14f; setTextColor(SAGE); setPadding(0, dp(6), 0, 0) })
            addView(current)
            addView(log, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        show(0, MotionEvent.TOOL_TYPE_UNKNOWN)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean { record("touch", event); return true }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean { record("hover", event); return true }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val device = event.device?.name ?: "?"
        add("key  ${KeyEvent.keyCodeToString(event.keyCode)} ${if (event.action == KeyEvent.ACTION_DOWN) "down" else "up"} (${event.keyCode}) from $device")
        // System keys (back, volume) still do their job; every other key is only listed.
        return if (event.isSystem) super.dispatchKeyEvent(event) else true
    }

    private fun record(kind: String, event: MotionEvent) {
        val index = event.actionIndex.coerceIn(0, event.pointerCount - 1)
        val tool = event.getToolType(index)
        val action = event.actionMasked
        val milestone = action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_HOVER_MOVE
        if (milestone || event.buttonState != lastButtons || tool != lastTool) {
            add("$kind ${MotionEvent.actionToString(action).removePrefix("ACTION_").lowercase()} ${toolName(tool)} buttons=${buttonNames(event.buttonState)}")
        }
        show(event.buttonState, tool)
    }

    private fun show(buttons: Int, tool: Int) {
        lastButtons = buttons; lastTool = tool
        current.text = getString(R.string.pen_test_now, toolName(tool), buttonNames(buttons))
    }

    private fun add(line: String) {
        lines.addFirst(line)
        while (lines.size > 40) lines.removeLast()
        log.text = lines.joinToString("\n")
    }

    private fun toolName(tool: Int) = when (tool) {
        MotionEvent.TOOL_TYPE_STYLUS -> "pen"
        MotionEvent.TOOL_TYPE_ERASER -> "eraser-end"
        MotionEvent.TOOL_TYPE_FINGER -> "finger"
        MotionEvent.TOOL_TYPE_MOUSE -> "mouse"
        else -> "—"
    }

    private fun buttonNames(state: Int): String = listOf(
        MotionEvent.BUTTON_STYLUS_PRIMARY to "PRIMARY", MotionEvent.BUTTON_STYLUS_SECONDARY to "SECONDARY",
        MotionEvent.BUTTON_PRIMARY to "MOUSE_PRIMARY", MotionEvent.BUTTON_SECONDARY to "MOUSE_SECONDARY",
        MotionEvent.BUTTON_TERTIARY to "TERTIARY", MotionEvent.BUTTON_BACK to "BACK", MotionEvent.BUTTON_FORWARD to "FORWARD",
    ).filter { state and it.first != 0 }.joinToString("+") { it.second }.ifEmpty { "none" }

    private companion object {
        val INK get() = FolioColors.Ink.toArgb()
        val CREAM get() = FolioColors.Sidebar.toArgb()
        val SAGE get() = FolioColors.Sage.toArgb()
    }
}
