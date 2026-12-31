package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The templates added for the New note sheet sit on the shelves they were made for. */
class NewTemplatesCatalogTest {
    private val shelves = mapOf(
        "Learn" to listOf("cornell-square", "reading-journal", "error-book", "class-schedule"),
        "Planner" to listOf("yearly", "task-planner", "day-plan", "time-matrix"),
        "Write" to listOf("legal-ruled", "essay", "field-grid", "four-line"),
        "Work" to listOf("meeting-minutes", "swot", "case-notes", "client-intake", "action-items"),
        "Art" to listOf("court-football", "court-basketball", "court-tennis"),
        "Medical" to listOf("ecg", "soap", "history-physical", "drug-cards", "differential", "anatomy-labels", "lab-fishbones", "rotation-log"),
        "Design" to listOf("wireframe-phone", "wireframe-tablet", "wireframe-desktop", "wireframe-watch", "crazy-8s", "journey-map", "persona", "user-flow", "usability-test", "design-critique"),
        "Code" to listOf("system-design", "database-tables", "api-sheet", "bug-report", "standup", "retrospective"),
        "Architecture" to listOf("perspective-one", "perspective-two", "scale-grid", "title-block", "elevation-sheet", "site-analysis"),
        "Teaching" to listOf("lesson-plan", "seating-chart", "grading-grid"),
        "Science" to listOf("engineering-paper", "log-graph", "polar-graph", "coordinate-plane"),
        "Music" to listOf("music", "guitar-tab", "chord-boxes", "drum-staff"),
    )

    @Test fun everyNewTemplateIsOnItsShelf() {
        shelves.forEach { (shelf, ids) -> ids.forEach { id -> assertEquals(shelf, NotebookTemplateCatalog.all.firstOrNull { it.id == id }?.category, id) } }
    }

    @Test fun theNewShelvesComeAfterMedicalInOrder() {
        assertEquals(listOf("Medical", "Design", "Code", "Architecture", "Teaching", "Science", "Music"), NotebookTemplateCatalog.categories.dropWhile { it != "Medical" })
    }

    @Test fun idsAreUnique() {
        val ids = NotebookTemplateCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.size >= 90)
    }
}
