package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class WritingSystemTest {
    @Test
    fun findsTheScriptsAFontMustCover() {
        val slide = "<a:t>KUTAJA</a:t><a:t>कुटजः कूटजः ॥१०२॥</a:t><a:t>ভারত</a:t><a:t>ภาษาไทย</a:t>"
        assertEquals(setOf(WritingSystem.Devanagari, WritingSystem.Bengali, WritingSystem.Thai), writingSystemsIn(slide))
    }

    @Test
    fun scriptsTheBundledFontsCoverNeedNothing() {
        // Latin, Greek, Cyrillic and Arabic are in the renderer's own fonts.
        assertEquals(emptySet(), writingSystemsIn("Café Ωμέγα Привет مرحبا 123"))
    }

    @Test
    fun eachScriptNamesItsNotoFamily() {
        assertEquals("Noto Sans Devanagari", WritingSystem.Devanagari.notoFamily)
        assertEquals("NotoSansDevanagari", WritingSystem.Devanagari.fileStem)
        assertEquals("Noto Sans Tamil", WritingSystem.Tamil.notoFamily)
    }
}
