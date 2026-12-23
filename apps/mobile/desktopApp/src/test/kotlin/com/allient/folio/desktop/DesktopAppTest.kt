package com.allient.folio.desktop

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.link_failed
import com.allient.folio.desktop.resources.link_refused
import com.allient.folio.home.HomePreferences
import com.allient.folio.link.LinkServer
import com.allient.folio.link.PairedDevice
import com.allient.folio.link.TabletSide
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The desktop app from a file to its pages, without a window. Pictures of the screens go to `build/screens`. */
@OptIn(ExperimentalTestApi::class)
class DesktopAppTest {
    private val directory = createTempDirectory("folio-desktop-test").toFile()
    private val workspace = Workspace(directory)
    private val vault = MemoryVault()
    private val kept = KeptLibrary(File(directory, "kept"), vault)
    private lateinit var state: DesktopState

    @BeforeTest fun english() = Locale.setDefault(Locale.ENGLISH)
    @AfterTest fun clean() { workspace.close(); directory.deleteRecursively() }

    private fun app(theme: String = "light", test: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1180, 820) {
        setContent {
            val scope = rememberCoroutineScope()
            state = remember { DesktopState(workspace, kept, scope) }
            DesktopApp(state, HomePreferences(theme = theme)) {}
        }
        test()
    }
    private fun ComposeUiTest.open(file: File) {
        runOnIdle { state.open(file) }
        waitUntil(timeoutMillis = 10_000) { !state.opening && (state.library != null || state.problem != null) }
    }
    private fun ComposeUiTest.shot(name: String) {
        // Thumbnails and pages are drawn on workers.
        Thread.sleep(500); waitForIdle()
        val bitmap = onAllNodes(isRoot()).onLast().captureToImage().asSkiaBitmap()
        File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }
    private fun ComposeUiTest.shows(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test fun aLibraryShowsItsFoldersAndFindsNotes() = app {
        shot("welcome")
        open(SampleLibrary.write(directory))
        // The first of the three first pages holds dark ink on the canvas's beige paper.
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag("notebook-Big map").captureToImage().asSkiaBitmap().let { map -> map.getColor(map.width / 2, 20) != 0xFFFAFAFA.toInt() } }
        shot("library")
        assertFalse(shows("notebook-In the trash"))
        onNodeWithTag("folder-Medicine").performClick()
        assertTrue(shows("notebook-Heart") && shows("notebook-Slides") && !shows("notebook-Big map"), "a folder shows what its subfolders hold")
        onNodeWithTag("folder-Cardiology").performClick()
        assertTrue(!shows("notebook-Heart") && shows("notebook-Slides"))
        onNodeWithTag("folder-all").performClick()
        onNodeWithTag("search").performTextInput("electro")
        assertTrue(shows("notebook-Slides") && !shows("notebook-Heart"), "typed text, without its accents")
    }

    @Test fun pagesTurnAndZoomFromTheKeyboardAndTheButtons() = app {
        open(SampleLibrary.write(directory))
        onNodeWithTag("notebook-Heart").performClick()
        onNodeWithTag("page-count").assertTextEquals("1 / 3")
        shot("pens")
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.PageDown) }
        waitForIdle()
        onNodeWithTag("page-count").assertTextEquals("2 / 3")
        shot("objects")
        onNodeWithTag("page-next").performClick(); waitForIdle()
        onNodeWithTag("page-count").assertTextEquals("3 / 3")
        onNodeWithTag("page-previous").performClick(); waitForIdle()
        onNodeWithTag("page-count").assertTextEquals("2 / 3")
        onNodeWithTag("zoom-in").performClick(); waitForIdle()
        onNodeWithTag("page-count").assertTextEquals("2 / 3")
        repeat(2) { onNodeWithTag("zoom-in").performClick(); waitForIdle() }
        // Wider than the window now: what was in the middle still is.
        val sheet = onNodeWithTag("page-1").fetchSemanticsNode().let { it.positionInRoot.x + it.size.width / 2f }
        assertEquals(1180 / 2f, sheet, 3f)
        shot("zoomed")
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertTrue(shows("search"))
    }

    @Test fun anInfiniteCanvasOpensWithEverythingInView() = app("dark") {
        open(SampleLibrary.write(directory))
        shot("library-dark")
        onNodeWithTag("notebook-Big map").performClick()
        shot("infinite")
        val picture = onNodeWithTag("infinite-canvas").captureToImage().asSkiaBitmap()
        assertTrue((0 until picture.width step 2).any { x -> (0 until picture.height step 2).any { y -> org.jetbrains.skia.Color.getR(picture.getColor(x, y)) < 90 } }, "ink")
    }

    @Test fun aSingleNotebookOpensAtOnceAndADamagedFileChangesNothing() = app {
        open(SampleLibrary.write(directory, SampleLibrary.notebooks.take(1)))
        assertTrue(shows("pages"))
        open(File(directory, "bad.folio").apply { writeText("no") })
        waitForIdle()
        assertTrue(shows("problem") && shows("pages"))
    }

    private fun tablet(allow: Boolean) = object : TabletSide {
        val devices = mutableListOf<PairedDevice>(); var asked = 0; val compared = CountDownLatch(1)
        override val name = "My tablet"
        override fun paired() = devices.toList()
        override fun remember(device: PairedDevice) { devices += device }
        override fun blocked() = Unit
        override fun approve(name: String, code: String, gone: () -> Boolean): Boolean { asked++; compared.await(10, TimeUnit.SECONDS); return allow }
        override fun library() = SampleLibrary.write(File(directory, "tablet").apply { mkdirs() })
        override fun sending(name: String, fraction: Float) = Unit
        override fun sent(name: String) = Unit
        override fun failed(error: Exception) = throw error
    }

    @Test fun notesComeFromATabletWithACodeOnlyTheFirstTime() {
        val tablet = tablet(true)
        LinkServer(tablet).use { server -> server.start(); app {
            onNodeWithTag("get-from-tablet").performClick()
            assertTrue(shows("tablet-dialog"))
            onNodeWithTag("tablet-address").performTextInput("127.0.0.1:${server.port}")
            onNodeWithTag("tablet-connect").performClick()
            waitUntil(timeoutMillis = 10_000) { shows("tablet-code") }
            shot("tablet-code"); tablet.compared.countDown()
            waitUntil(timeoutMillis = 10_000) { state.library != null && !state.opening }
            assertEquals("My tablet", state.library!!.name); assertTrue(state.isKept && !shows("tablet-dialog"))
            runOnIdle { state.get(FoundTablet("My tablet", "127.0.0.1", server.port)) }
            val before = state.library
            waitUntil(timeoutMillis = 10_000) { state.library !== before && !state.opening }
            assertEquals(1, tablet.asked)
        } }
    }

    @Test fun aRefusalAndAMissingTabletLeaveTheNotesAsTheyWere() {
        val tablet = tablet(false).apply { compared.countDown() }
        LinkServer(tablet).use { server -> server.start(); app {
            open(SampleLibrary.write(directory)); val before = state.library
            runOnIdle { state.get(FoundTablet("t", "127.0.0.1", server.port)) }
            waitUntil(timeoutMillis = 10_000) { state.problem == Res.string.link_refused }
            server.close(); runOnIdle { state.problem = null; state.get(FoundTablet("t", "127.0.0.1", server.port)) }
            waitUntil(timeoutMillis = 10_000) { state.problem == Res.string.link_failed }
            assertTrue(state.library === before && kept.tablets().isEmpty())
        } }
    }

    @Test fun addressesAreReadAsTheTabletShowsThem() {
        assertEquals(FoundTablet("192.168.1.20", "192.168.1.20", 43817), tabletAt(" 192.168.1.20:43817 "))
        for (bad in listOf("", "192.168.1.20", "a:0", "a:70000", "http://a:80")) assertEquals(null, tabletAt(bad))
    }

    @Test fun notesComeBackNextTimeAndCanBeRemoved() {
        val file = SampleLibrary.write(directory)
        app { open(file); shot("library-kept") }
        file.delete()
        app {
            runOnIdle { state.reopen() }
            waitUntil(timeoutMillis = 10_000) { state.library != null && !state.opening }
            assertTrue(shows("notebook-Heart"))
            onNodeWithTag("remove-kept").performClick()
            shot("remove")
            onNodeWithTag("remove-confirm").performClick()
            waitUntil(timeoutMillis = 10_000) { state.library == null && !state.opening }
            assertTrue(shows("open-file"))
        }
        assertFalse(kept.exists); assertEquals(null, vault.key)
    }

    @Test fun notesShowWithoutAPlaceForTheirKey() {
        vault.refuses = true
        app {
            open(SampleLibrary.write(directory))
            assertTrue(shows("problem") && shows("notebook-Heart") && !shows("remove-kept"))
        }
        assertFalse(kept.exists)
    }

    @Test fun onlyTheEncryptedCopyStaysOnTheComputer() {
        val file = SampleLibrary.write(directory)
        val before = file.readBytes()
        assertFails { workspace.open(File(directory, "bad.folio").apply { writeText("no") }) }
        val root = directory.listFiles()!!.single { it.name.startsWith("folio-desktop-") }
        assertTrue(root.list()!!.isEmpty(), "a failed file leaves nothing")
        workspace.open(file)
        val left = File(directory, "folio-desktop-999999999-x").apply { mkdirs(); resolve("note").writeText("x") }
        val second = Workspace(directory)
        assertFalse(left.exists(), "a killed run's folder is removed")
        assertTrue(root.exists(), "a running one's is not")
        workspace.close(); second.close()
        assertFalse(root.exists())
        assertTrue(before.contentEquals(file.readBytes()))
    }
}
