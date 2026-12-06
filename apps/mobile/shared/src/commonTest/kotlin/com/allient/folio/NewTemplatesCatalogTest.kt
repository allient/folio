package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The templates added for the New note sheet sit on the shelves they were made for. */
class NewTemplatesCatalogTest {
    private val shelves = mapOf(
        "Learn" to listOf("cornell-square", "reading-journal", "error-book", "class-schedule"),
        "Planner" to listOf("yearly", "task-planner", "time-matrix"),
        "Write" to listOf("legal-ruled", "essay", "field-grid", "four-line"),
        "Work" to listOf("meeting-minutes", "swot"),
        "Art" to listOf("guitar-tab", "court-football", "court-basketball", "court-tennis"),
    )

    @Test fun everyNewTemplateIsOnItsShelf() {
        shelves.forEach { (shelf, ids) -> ids.forEach { id -> assertEquals(shelf, NotebookTemplateCatalog.all.firstOrNull { it.id == id }?.category, id) } }
    }

    @Test fun idsAreUnique() {
        val ids = NotebookTemplateCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.size >= 50)
    }
}
