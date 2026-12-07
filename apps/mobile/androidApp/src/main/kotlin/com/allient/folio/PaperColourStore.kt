package com.allient.folio

import android.content.Context

/**
 * Keeps [NewNoteMemory] in the app's preferences: the New note sheet's last paper colour, size and orientation, and the custom
 * colours picked lately, which the editor's Templates dialog offers too. Only this device; nothing of it is in a note.
 */
internal class PaperColourStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("paper-colours", Context.MODE_PRIVATE)

    fun read(): NewNoteMemory = NewNoteMemory.decode(preferences.getString(KEY, "").orEmpty())

    fun write(memory: NewNoteMemory) { preferences.edit().putString(KEY, NewNoteMemory.encode(memory)).apply() }

    /** Remembers [hex] as the newest custom colour, keeping the rest of the memory. */
    fun pushRecent(hex: String): NewNoteMemory = read().let { it.copy(recents = NewNoteMemory.pushRecent(it.recents, hex)) }.also(::write)

    private companion object { const val KEY = "memory" }
}
