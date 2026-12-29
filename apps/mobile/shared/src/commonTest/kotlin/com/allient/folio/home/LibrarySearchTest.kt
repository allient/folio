package com.allient.folio.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibrarySearchTest {
    private fun note(id: String, title: String, text: String = "", folder: String? = null, opened: Long = 0, favorite: Boolean = false, tags: List<String> = emptyList(), infinite: Boolean = false) =
        HomeNotebook(id, title, 1, folder, favorite, opened, opened, "", tags, text, infinite = infinite)
    private fun book(id: String, title: String, author: String = "", opened: Long = 0, progress: Float = 0f, missing: Boolean = false) =
        HomeBook(id, title, author, "pdf", null, false, opened, 0, "", progress, 10, missing)
    private fun search(query: String, notes: List<HomeNotebook> = emptyList(), books: List<HomeBook> = emptyList(), folders: List<NoteFolder> = emptyList(), boards: List<HomeBoard> = emptyList()) =
        LibrarySearch.search(query, folders, notes, books, boards)

    @Test fun neitherAccentsNorCapitalsMatter() {
        val notes = listOf(note("a", "Cálculo II"), note("b", "Física"))
        assertEquals(listOf("a"), search("CALCULO", notes).found.map { it.id })
        assertEquals(listOf("b"), search("fisica", notes).found.map { it.id })
        assertEquals(listOf("c"), search("ışık", listOf(note("c", "Isik"))).found.map { it.id })
        // Every accented letter has its plain one.
        assertEquals("aaaaaaaaacccddeeeeeeegiiiiiilnnnoooooooorssssttuuuuuuuyyzzz", LibrarySearch.fold("áàâäãåāăąçćčďđéèêëēęěğíìîïīıłñńňóòôöõøōőřśşšșťțúùûüūůűýÿźżž"))
    }

    @Test fun everyWordHasToBeFoundInAnyOrder() {
        val notes = listOf(note("a", "Cell biology", "The mitosis phase"), note("b", "Cell phones"))
        assertEquals(listOf("a"), search("mitosis  cell", notes).found.map { it.id })
        assertTrue(search("cell chemistry", notes).found.isEmpty())
    }

    @Test fun titlesComeBeforeTextAndNewerBeforeOlder() {
        val notes = listOf(note("text", "Other", "about plants"), note("inside", "Houseplants"), note("old", "Plants", opened = 1), note("new", "Plants", opened = 2))
        assertEquals(listOf("new", "old", "inside", "text"), search("plants", notes).found.map { it.id })
    }

    @Test fun aFolderNameHelpsButDoesNotBringEverythingInIt() {
        val folders = listOf(NoteFolder("f", "Chemistry"))
        val notes = listOf(note("a", "Exam", folder = "f"), note("b", "Exam"), note("c", "Lab", folder = "f"))
        assertEquals(listOf("f"), search("chemistry", notes, folders = folders).found.map { it.id })
        assertEquals(listOf("a"), search("exam chemistry", notes, folders = folders).found.map { it.id })
    }

    @Test fun findsEveryKindAndTagsAndAuthors() {
        val found = search("map", listOf(note("n", "Map"), note("c", "Map", infinite = true), note("t", "Paris", tags = listOf("map"))), listOf(book("b", "Atlas", "Ann Mapson")), listOf(NoteFolder("f", "Maps")), listOf(HomeBoard("l", "Mind map", 0))).found
        assertEquals(mapOf("n" to FoundKind.Note, "c" to FoundKind.Canvas, "t" to FoundKind.Note, "b" to FoundKind.Book, "f" to FoundKind.Folder, "l" to FoundKind.Board), found.associate { it.id to it.kind })
        assertEquals(listOf("t"), search("#map", listOf(note("n", "Map"), note("t", "Paris", tags = listOf("map")))).found.map { it.id })
    }

    @Test fun aTagMayHoldSpaces() {
        val notes = listOf(note("a", "Mitosis", tags = listOf("cell cycle")), note("b", "Bikes", tags = listOf("cycle")), note("c", "Cell cycle"))
        assertEquals(listOf("a"), search("#cell #cycle", notes).found.map { it.id })
        assertEquals(setOf("a", "b"), search("#cycle", notes).found.map { it.id }.toSet())
    }

    @Test fun showsTheLineThatHoldsTheWords() {
        val text = "First line of the page\nThe quick brown fox jumps over the lazy dog near the river bank " + "and goes on ".repeat(20)
        val excerpt = search("lazy", listOf(note("a", "Animals", text))).found.single().excerpt
        assertTrue("lazy dog near the river" in excerpt, excerpt)
        assertTrue(excerpt.startsWith("…") && excerpt.endsWith("…") && '\n' !in excerpt && excerpt.length < 140, excerpt)
        assertEquals("", search("animals", listOf(note("a", "Animals", text))).found.single().excerpt)
        assertEquals("", LibrarySearch.excerpt("nothing", listOf("else")))
        // A character made of two is never cut in half, also where there are no spaces.
        (0..40).forEach { n -> val piece = LibrarySearch.excerpt("a".repeat(n) + "😀".repeat(40) + "x" + "😀".repeat(80), listOf("x"))
            assertTrue(piece.indices.none { piece[it].isHighSurrogate() && !(piece.getOrNull(it + 1)?.isLowSurrogate() ?: false) || piece[it].isLowSurrogate() && !(piece.getOrNull(it - 1)?.isHighSurrogate() ?: false) }, "$n") }
    }

    @Test fun marksTheWordsWhereTheyAre() {
        assertEquals(listOf(0..2, 5..7), LibrarySearch.marks("Más, más", listOf("mas")))
        assertEquals(listOf(0..5), LibrarySearch.marks("abcdef", listOf("abcd", "cdef")))
        assertEquals(emptyList(), LibrarySearch.marks("abc", listOf("x")))
        assertEquals(listOf(0..2), LibrarySearch.marks("map", listOf("#map")))
    }

    @Test fun aSlipOfThePenFindsTheNameItMeant() {
        val notes = listOf(note("a", "Chemistry"), note("b", "Map"))
        val near = search("chemsitry", notes)
        assertTrue(near.near); assertEquals(listOf("a"), near.found.map { it.id })
        assertTrue(search("mop", notes).found.isEmpty()) // Too short to guess.
        assertTrue(!search("chem", notes).near)
        assertEquals(1, LibrarySearch.distance("abcd", "abdc")); assertEquals(0, LibrarySearch.distance("a", "a")); assertEquals(2, LibrarySearch.distance("", "ab"))
    }

    @Test fun suggestsEachThingOnceWithItsReason() {
        val day = 86_400_000L; val now = 100 * day
        val folders = listOf(NoteFolder("f", "Physics"), NoteFolder("e", "Chemistry", exam = 110))
        val notes = listOf(note("last", "Last", folder = "f", opened = now - 1), note("same", "Same", folder = "f"), note("exam", "Atoms", folder = "e", opened = now - 40 * day), note("fav", "Loved", opened = now - 50 * day, favorite = true), note("other", "Other", opened = now - 2 * day), note("never", "Never"))
        val books = listOf(book("read", "Novel", opened = now - 3 * day, progress = .4f), book("gone", "Gone", opened = now - 1, progress = .4f, missing = true))
        val shown = LibrarySearch.forYou(folders, notes, books, now, 100)
        assertEquals(listOf("last" to SuggestionReason.Continue, "read" to SuggestionReason.Reading, "exam" to SuggestionReason.Exam, "same" to SuggestionReason.SameFolder, "fav" to SuggestionReason.Favorite, "other" to SuggestionReason.Recent), shown.map { it.id to it.reason })
        assertEquals("Chemistry", shown[2].folder)
        assertTrue(LibrarySearch.forYou(folders, notes, books, now, 111).none { it.reason == SuggestionReason.Exam })
        assertTrue(LibrarySearch.forYou(emptyList(), emptyList(), emptyList(), now, 100).isEmpty())
    }

    @Test fun remembersTheLastSearches() {
        assertEquals(listOf("calculo", "b"), LibrarySearch.remember(listOf("b", "Cálculo"), " calculo "))
        assertEquals(listOf("b"), LibrarySearch.remember(listOf("b"), "x"))
        assertEquals(LibrarySearch.RECENT_MAX, (1..20).fold(emptyList<String>()) { all, n -> LibrarySearch.remember(all, "word $n") }.size)
        val kept = listOf("cell cycle", "álgebra")
        assertEquals(kept, RecentSearches.decode(RecentSearches.encode(kept))); assertEquals(emptyList(), RecentSearches.decode(""))
    }
}
