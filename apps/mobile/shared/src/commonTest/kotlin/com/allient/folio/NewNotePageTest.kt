package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The New note sheet's size, orientation and category choices land on the page model that already exists. */
class NewNotePageTest {
    @Test fun verticalPagesAreTheDevicePortraitPageForEverySize() {
        NewNotePage.sizes.forEach { assertEquals(0f, NewNotePage.pageAspect(it.id, landscape = false), it.id) }
    }

    @Test fun horizontalPagesAreWidePagesInTheStoredRange() {
        NewNotePage.sizes.forEach { size ->
            val aspect = NewNotePage.pageAspect(size.id, landscape = true)
            assertTrue(aspect in .25f..1f, "${size.id} $aspect")
            assertEquals(size.widthMm.toFloat() / size.heightMm, aspect, .0001f)
        }
    }

    @Test fun theSizesAreTheSixAskedFor() {
        assertEquals(listOf("A3", "A4", "A5", "B3", "B4", "B5"), NewNotePage.sizes.map { it.id })
        assertEquals("A4", NewNotePage.size("nonsense").id)
    }

    @Test fun theTabsFollowTheAskedOrderAndEveryOneHasTemplates() {
        assertEquals(listOf("Recommended", "General", "Learn", "Planner", "Write", "Work", "Art", "Medical", "Design", "Code", "Architecture", "Teaching", "Science", "Music"), NewNotePage.tabs.filter { it != "Custom" })
        NewNotePage.tabs.filter { it != "Custom" }.forEach { assertTrue(NotebookTemplateCatalog.inCategory(it).isNotEmpty(), it) }
    }

    @Test fun everyBuiltInTemplateIsReachableFromATab() {
        val reachable = NewNotePage.tabs.filter { it != "Custom" && it != "Recommended" }.flatMap { NotebookTemplateCatalog.inCategory(it) }.map { it.id }.toSet()
        NotebookTemplateCatalog.all.filter { it.category != "Legacy" }.forEach { assertTrue(it.id in reachable, it.id) }
    }

    @Test fun recommendedTemplatesExist() {
        NotebookTemplateCatalog.inCategory("Recommended").forEach { assertNotNull(NotebookTemplateCatalog.all.firstOrNull { t -> t.id == it.id }, it.id) }
        assertTrue(NotebookTemplateCatalog.inCategory("Recommended").first().id == "blank")
    }

    @Test fun theOldCustomPaperIdsStillResolve() {
        listOf("custom-grid", "custom-ruled", "custom-dots").forEach { id -> assertNotNull(NotebookTemplateCatalog.all.firstOrNull { it.id == id }, id) }
    }

    private val library = listOf(
        com.allient.folio.home.OwnTemplateItem("newest-wide", true), com.allient.folio.home.OwnTemplateItem("tall-b", false),
        com.allient.folio.home.OwnTemplateItem("wide-a", true), com.allient.folio.home.OwnTemplateItem("tall-a", false),
    )

    @Test fun theCustomShelfListsOnlyTheTemplatesOfTheChosenOrientationNewestFirst() {
        assertEquals(listOf("tall-b", "tall-a"), com.allient.folio.home.OwnTemplates.matching(library, landscape = false).map { it.id })
        assertEquals(listOf("newest-wide", "wide-a"), com.allient.folio.home.OwnTemplates.matching(library, landscape = true).map { it.id })
    }

    @Test fun aLibraryWithNoneOfTheChosenOrientationListsNothing() {
        assertTrue(com.allient.folio.home.OwnTemplates.matching(library.filter { it.landscape }, landscape = false).isEmpty())
    }

    @Test fun tilesOfOneOrientationShareOneShape() {
        NewNotePage.sizes.forEach { size ->
            assertTrue(NewNotePage.shape(size.id, landscape = false) > 1f, size.id)
            assertTrue(NewNotePage.shape(size.id, landscape = true) < 1f, size.id)
        }
    }
}
