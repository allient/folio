package com.allient.folio

import android.content.SharedPreferences
import com.allient.folio.reader.TapZones

internal data class ReaderGesturePreferences(
    val stylusWriting: Boolean = false,
    /** Holding a word of a PDF selects it. */
    val clickLongPress: Boolean = true,
    val slide: Boolean = true,
    val pinch: Boolean = true,
    val systemBars: Boolean = true,
    val bottom: Boolean = true,
    /** A tap turns the page, where [tapZones] says so. */
    val sides: Boolean = true,
    val back: Boolean = true,
    /** Off (default): the pen bar stays on screen while writing. On: it hides when a pen is picked and a finger tap in the middle shows it. */
    val hideBarWhileWriting: Boolean = false,
    /** What a tap does in each part of the page. */
    val tapZones: TapZones = TapZones(),
) {
    fun save(preferences: SharedPreferences) {
        preferences.edit().putBoolean("gestureStylus", stylusWriting).putBoolean("gestureClick", clickLongPress)
            .putBoolean("gestureSlide", slide).putBoolean("gesturePinch", pinch).putBoolean("gestureSystemBars", systemBars)
            .putBoolean("gestureBottom", bottom).putBoolean("gestureTapTurns", sides).putBoolean("gestureBack", back)
            .putBoolean("gestureHideBar", hideBarWhileWriting).putString("gestureTapZones", tapZones.stored()).apply()
    }
    companion object {
        fun read(preferences: SharedPreferences) = ReaderGesturePreferences(
            preferences.getBoolean("gestureStylus", false), preferences.getBoolean("gestureClick", true),
            preferences.getBoolean("gestureSlide", true), preferences.getBoolean("gesturePinch", true),
            preferences.getBoolean("gestureSystemBars", true), preferences.getBoolean("gestureBottom", true),
            // Two switches turned these taps off up to 1.0.66.
            preferences.getBoolean("gestureTapTurns", preferences.getBoolean("gestureSides", true) && preferences.getBoolean("gestureClick", true)), preferences.getBoolean("gestureBack", true),
            preferences.getBoolean("gestureHideBar", false), TapZones.of(preferences.getString("gestureTapZones", null)),
        )
    }
}
