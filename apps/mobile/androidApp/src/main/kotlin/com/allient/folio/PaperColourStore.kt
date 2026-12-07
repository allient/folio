package com.allient.folio

import android.content.Context
import androidx.compose.runtime.mutableStateOf

/**
 * Keeps [NewNoteMemory] in the app's preferences: the New note sheet's last paper colour, size and orientation, and the custom
 * colours picked lately, which the editor's Templates dialog offers too. Only this device; nothing of it is in a note.
 * There is one memory for the whole app: every store reads and changes the same value, which is also observable state, so the
 * home screen and the editor never see different recent colours.
 */
internal class PaperColourStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("paper-colours", Context.MODE_PRIVATE)

    /** The memory now; reading it in a composable makes that composable follow later changes. */
    fun read(): NewNoteMemory = shared.value ?: NewNoteMemory.decode(preferences.getString(KEY, "").orEmpty()).also { shared.value = it }

    fun write(memory: NewNoteMemory) { shared.value = memory; preferences.edit().putString(KEY, NewNoteMemory.encode(memory)).apply() }

    /** Changes the memory as it is now, so a change made elsewhere meanwhile is never lost. */
    fun update(change: (NewNoteMemory) -> NewNoteMemory): NewNoteMemory = change(read()).also(::write)

    /** Remembers [hex] as the newest custom colour, keeping the rest of the memory. */
    fun pushRecent(hex: String): NewNoteMemory = update { it.copy(recents = NewNoteMemory.pushRecent(it.recents, hex)) }

    private companion object {
        const val KEY = "memory"
        val shared = mutableStateOf<NewNoteMemory?>(null)
    }
}
