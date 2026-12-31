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
    /** The pen bar hides as soon as something is written; a finger tap in the middle or on the tab at the top shows it again. */
    val hideBarWhileWriting: Boolean = true,
    /** What a tap does in each part of the page. */
    val tapZones: TapZones = TapZones(),
) {
    fun save(preferences: SharedPreferences) {
        preferences.edit().putBoolean("gestureStylus", stylusWriting).putBoolean("gestureClick", clickLongPress)
            .putBoolean("gestureSlide", slide).putBoolean("gesturePinch", pinch).putBoolean("gestureSystemBars", systemBars)
            .putBoolean("gestureBottom", bottom).putBoolean("gestureTapTurns", sides).putBoolean("gestureBack", back)
            .putBoolean("gestureBarHides", hideBarWhileWriting).putString("gestureTapZones", tapZones.stored()).apply()
    }
    companion object {
        fun read(preferences: SharedPreferences) = ReaderGesturePreferences(
            preferences.getBoolean("gestureStylus", false), preferences.getBoolean("gestureClick", true),
            preferences.getBoolean("gestureSlide", true), preferences.getBoolean("gesturePinch", true),
            preferences.getBoolean("gestureSystemBars", true), preferences.getBoolean("gestureBottom", true),
            // Two switches turned these taps off up to 1.0.66.
            preferences.getBoolean("gestureTapTurns", preferences.getBoolean("gestureSides", true) && preferences.getBoolean("gestureClick", true)), preferences.getBoolean("gestureBack", true),
            // A name of its own: "gestureHideBar" (up to 1.0.66) was off for everyone who had changed any other gesture.
            preferences.getBoolean("gestureBarHides", true), TapZones.of(preferences.getString("gestureTapZones", null)),
        )
    }
}
