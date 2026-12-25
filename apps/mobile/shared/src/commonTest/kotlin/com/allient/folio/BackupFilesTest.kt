package com.allient.folio

import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupFilesTest {
    @Test fun onlyTheNamesOfOurArchivesAreSafe() {
        for (path in listOf("manifest.json", "notebook.json.zst", "library.json.zst", "notebooks/a/notebook.json.zst", "assets/ab/c.png")) assertTrue(ArchivePaths.isSafe(path), path)
        for (path in listOf("", " ", "/manifest.json", "../manifest.json", "notebooks/../../x", "notebooks//x", "assets/./x", "assets\\x", "other.txt", "notebooks/a/")) assertFalse(ArchivePaths.isSafe(path), path)
    }

    @Test fun pathsAreFoundAndRewrittenWhereverTheySit() {
        val tree = NotebookJsonReader().metadata("""{"images":[{"path":"a.png","x":1},{"path":""}],"deep":{"path":"b.ttf","list":[{"path":"c"}]},"path":7}""")
        val seen = mutableListOf<String>()
        ArchivePaths.visit(tree) { seen += it; "new/$it" }
        assertEquals(listOf("a.png", "b.ttf", "c"), seen.sorted())
        assertEquals("""{"images":[{"path":"new\/a.png","x":1},{"path":""}],"deep":{"path":"new\/b.ttf","list":[{"path":"new\/c"}]},"path":7}""", tree.toString())
    }

    @Test fun aCopyStopsAsSoonAsItPassesItsLimit() {
        val source = Buffer().writeUtf8("x".repeat(20_000)); val sink = Buffer()
        assertEquals(20_000, copyBounded(source, sink, 20_000) { error("too large") })
        assertEquals(20_000, sink.size)
        val big = Buffer().writeUtf8("x".repeat(20_001))
        assertFailsWith<IllegalStateException> { copyBounded(big, Buffer(), 20_000) { error("too large") } }
    }

    @Test fun theLimitsKeepTheirDefaults() {
        val limits = BackupLimits()
        assertEquals(BackupSizes.MAX_METADATA_BYTES, limits.metadataBytes)
        assertEquals(2048L * 1024 * 1024, limits.totalBytes)
        assertEquals(20_000, BackupSizes.MAX_BACKUP_ENTRIES)
    }
}
