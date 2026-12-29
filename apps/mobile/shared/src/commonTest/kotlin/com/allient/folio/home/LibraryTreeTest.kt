package com.allient.folio.home

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryTreeTest {
    private val inside = mapOf("work" to listOf("f:bank", "plan"), "bank" to listOf("account"), "empty" to emptyList())
    private fun rows(vararg open: String) = treeRows(listOf("f:work", "f:empty", "diary"), open.toSet(),
        { it.removePrefix("f:").takeIf { _ -> it.startsWith("f:") } }, { inside[it].orEmpty().isNotEmpty() }, { inside[it].orEmpty() })

    @Test fun closedFoldersShowNothingOfWhatTheyHold() {
        assertEquals(listOf("f:work", "f:empty", "diary"), rows().map { it.item })
        assertEquals(listOf(true, false, false), rows().map { it.holds })
        // A folder inside a closed one stays hidden, though it is open itself.
        assertEquals(3, rows("bank").size)
    }

    @Test fun anOpenFolderIsFollowedByItsContentsOneStepIn() {
        assertEquals(listOf("f:work" to 0, "f:bank" to 1, "account" to 2, "plan" to 1, "f:empty" to 0, "diary" to 0), rows("work", "bank").map { it.item to it.depth })
        assertEquals(listOf(true, false), rows("work").filter { it.holds }.map { it.open })
    }

    @Test fun aFolderInsideItselfEnds() =
        assertEquals(2, treeRows(listOf("a"), setOf("a"), { it }, { true }, { listOf("a") }).size)

    @Test fun whatLiesInAMovedFolderStaysInIt() {
        val folders = listOf(NoteFolder("work", "Work"), NoteFolder("bank", "Bank", parentId = "work"), NoteFolder("home", "Home"))
        val placed = mapOf("plan" to "work", "account" to "bank", "recipe" to "home", "diary" to null)
        assertEquals(setOf("recipe", "diary"), folders.movedAlone(setOf("work"), placed.keys, placed::get))
        assertEquals(placed.keys, folders.movedAlone(emptySet(), placed.keys, placed::get))
    }
}
