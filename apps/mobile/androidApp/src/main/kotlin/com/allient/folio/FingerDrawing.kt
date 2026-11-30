package com.allient.folio

import android.content.SharedPreferences
import android.view.MotionEvent

/** "Write with finger", shared by notebooks and the PDF reader and stored in the `editor` preferences. */
internal object FingerDrawing {
    const val KEY = "fingerDrawing"
    private const val PEN_SEEN = "penSeen"
    /** How long after the pen was last seen (touching or hovering) finger touches stay ignored as a palm. */
    const val PALM_GRACE_MS = 700L
    /** Finger strokes that ended this long before the pen touched are taken back as palm marks, if small. */
    const val PALM_UNDO_MS = 500L
    /** "Small" for those palm marks: both sides under this many dp. */
    const val PALM_MARK_DP = 48f

    fun read(preferences: SharedPreferences): Boolean = preferences.getBoolean(KEY, true)

    /**
     * The first pen touch on this device turns finger writing off, so a hand resting on the screen
     * can't draw. After that the switch is the person's own. Returns true when it was switched off.
     */
    fun penUsed(preferences: SharedPreferences): Boolean {
        if (preferences.getBoolean(PEN_SEEN, false)) return false
        val wasOn = read(preferences)
        preferences.edit().putBoolean(PEN_SEEN, true).putBoolean(KEY, false).apply()
        return wasOn
    }

    fun isPen(event: MotionEvent, index: Int): Boolean =
        event.getToolType(index).let { it == MotionEvent.TOOL_TYPE_STYLUS || it == MotionEvent.TOOL_TYPE_ERASER }
}
