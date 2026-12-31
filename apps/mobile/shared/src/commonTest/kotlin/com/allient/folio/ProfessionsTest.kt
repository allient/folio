package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProfessionsTest {
    private val tabs = listOf("Custom", "Recommended", "General", "Learn", "Work", "Medical", "Music")

    @Test fun shelfMovesAfterRecommended() {
        assertEquals(listOf("Custom", "Recommended", "Medical", "General", "Learn", "Work", "Music"), Professions.shelves(tabs, "medical"))
        assertEquals(listOf("Music", "General"), Professions.shelves(listOf("General", "Music"), "music"))
    }

    @Test fun generalAndUnknownChangeNothing() {
        assertEquals(tabs, Professions.shelves(tabs, Professions.GENERAL))
        assertEquals(tabs, Professions.shelves(tabs, "astronaut"))
        assertEquals(tabs, Professions.shelves(tabs, Professions.UNSET))
    }

    @Test fun storedValuesAreChecked() {
        assertEquals("medical", Professions.stored("medical"))
        assertEquals(Professions.GENERAL, Professions.stored("general"))
        assertEquals(Professions.UNSET, Professions.stored("astronaut"))
        assertEquals(Professions.UNSET, Professions.stored(null))
    }

    @Test fun recommendedLeadsWithTheField() {
        val known = setOf("soap", "ecg", "lined", "cornell", "history-physical", "lab-fishbones")
        assertEquals(listOf("soap", "history-physical", "lab-fishbones", "ecg", "lined", "cornell"),
            Professions.recommended(listOf("lined", "soap", "cornell"), "medical") { it in known })
        assertEquals(listOf("lined", "cornell"), Professions.recommended(listOf("lined", "cornell"), Professions.GENERAL) { it in known })
    }

    @Test fun stampsAndSymbolsOpenOnTheField() {
        assertEquals(Stamps.MEDICAL, Professions.stampGroups("medical").first())
        assertEquals(Stamps.ARCHITECTURE, Professions.stampGroups("architecture").first())
        assertEquals(Stamps.groups.toSet(), Professions.stampGroups("software").toSet())
        assertEquals(SymbolSets.CODE, Professions.symbolSets("software").first())
        assertEquals(SymbolSets.ids, Professions.symbolSets(Professions.GENERAL))
    }

    @Test fun newBarsAreShort() {
        for (id in Professions.ids + Professions.UNSET) {
            val tools = Professions.toolbar(id)
            assertTrue(tools.size in 11..12, "$id has ${tools.size}")
            assertEquals(tools.size, tools.toSet().size, id)
            assertTrue("Pages" in tools && "Lasso" in tools && "Beautify" in tools, id)
        }
        assertTrue(Professions.ids.all { "Study" in Professions.toolbar(it) }, "the example of Study says to tap it")
    }

    @Test fun everyProfessionPointsAtKnownThings() {
        for (p in Professions.all) {
            assertTrue(p.stamps.all { it in Stamps.groups }, p.id)
            assertTrue(p.symbols.all { it in SymbolSets.ids }, p.id)
            assertTrue(p.templates.isNotEmpty(), p.id)
        }
        SymbolSets.ids.forEach { assertTrue(SymbolSets.symbols(it).isNotEmpty(), it) }
    }
}
