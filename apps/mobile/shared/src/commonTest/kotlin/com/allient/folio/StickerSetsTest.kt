package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StickerSetsTest {
    @Test fun thePersonsOwnSetComesFirstAndNoneIsLost() {
        val all = (listOf(StickerSets.medical) + StickerSets.fields).map { it.field }
        assertEquals(all, StickerSets.fieldsFor("").map { it.field })
        assertEquals(all, StickerSets.fieldsFor("medical").map { it.field })
        val music = StickerSets.fieldsFor("music").map { it.field }
        assertEquals(listOf("music", "medical"), music.take(2))
        assertEquals(all.toSet(), music.toSet())
        assertEquals(all.size, music.size)
    }

    @Test fun everySetHasAnIconAndStickers() {
        (StickerSets.general + StickerSets.medical + StickerSets.fields).forEach { assertTrue(it.icon.isNotEmpty() && it.emoji.length > 20) }
    }
}
