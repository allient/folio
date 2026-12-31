package com.allient.folio.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.allient.folio.JObject
import com.allient.folio.Notebook
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.link_failed
import com.allient.folio.desktop.resources.link_refused
import com.allient.folio.desktop.resources.not_kept
import com.allient.folio.home.HomePreferences
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.util.Locale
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
    // Short, because the path of a socket may have about 100 characters.
    private val directory = createTempDirectory("app").toFile()
    private val workspace = Workspace(directory)
    private val vault = MemoryVault()
    private var kept = KeptLibrary(File(directory, "kept"), vault)
    private lateinit var state: DesktopState

    @BeforeTest fun english() = Locale.setDefault(Locale.ENGLISH)
    @AfterTest fun clean() { workspace.close(); directory.deleteRecursively() }

    private val chosen = mutableListOf<UploadWay>()
    private val settings = File(directory, "view.properties")
    private val asked = mutableListOf<List<Int>?>()
    private val copied = mutableListOf<String>()
    private val choose = object : Choose { override fun folioFile() = Unit; override fun uploads(way: UploadWay) { chosen += way }; override fun pdf(note: Notebook, only: List<Int>?) { asked += only; state.savePdf(note, only, File(directory, "saved.pdf")) } }

    /** Everything on the window's thread, as in the real app. The scope of a test goes on where a worker ended, so on several threads at once. */
    @androidx.compose.runtime.Composable private fun windowScope() = rememberCoroutineScope().let { remember { kotlinx.coroutines.CoroutineScope(it.coroutineContext + kotlinx.coroutines.Dispatchers.Main.immediate) } }

    private fun app(theme: String = "light", width: Int = 1180, test: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width, 820) {
        setContent {
            val scope = windowScope()
            state = remember { DesktopState(workspace, kept, scope, ViewSettings(settings), Assistants.socket(directory)) }
            DesktopApp(state, HomePreferences(theme = theme), choose, copy = { copied += it; true })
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
    private fun ComposeUiTest.shows(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun aLibraryShowsItsFoldersAndFindsNotes() = app {
        shot("welcome")
        assertFalse(shows("remove-kept"), "nothing is kept yet")
        open(SampleLibrary.write(directory))
        // The first of the three first pages holds dark ink on the canvas's beige paper.
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag("notebook-Big map").captureToImage().asSkiaBitmap().let { map -> map.getColor(map.width / 2, 20) != 0xFFFAFAFA.toInt() } }
        shot("library")
        assertFalse(shows("notebook-In the trash"))
        onNodeWithTag("folder-Medicine").performClick()
        assertTrue(shows("notebook-Heart") && shows("notebook-Slides") && !shows("notebook-Big map"), "a folder shows what its subfolders hold")
        onNodeWithTag("folder-Cardiology").performClick()
        assertTrue(!shows("notebook-Heart") && shows("notebook-Slides"))
        onNodeWithTag("fold-Medicine").performClick(); waitForIdle()
        assertTrue(!shows("folder-Cardiology") && shows("folder-Medicine") && !shows("notebook-Heart"), "folding hides the subfolder and opens nothing")
        shot("folded")
        onNodeWithTag("folder-all").performClick(); onNodeWithTag("folder-card-Medicine").performClick(); onNodeWithTag("folder-card-Cardiology").performClick(); waitForIdle()
        assertTrue(shows("folder-Cardiology"), "a folder opened elsewhere shows in the sidebar")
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

    private fun ComposeUiTest.waitFor(what: String, check: () -> Boolean) = waitUntil(what, 15_000, check)
    private fun ComposeUiTest.connect(tablet: SampleTablet) {
        tablet.compared.countDown()
        runOnIdle { state.get(FoundTablet("My tablet", "127.0.0.1", tablet.server.port)) }
        agree(); waitFor("everything is here") { state.connection?.fraction == 1f }
    }
    /** Says yes to the code when there is one to compare. */
    private fun ComposeUiTest.agree() {
        waitFor("the code or the notes") { shows("tablet-same-code") || state.connection != null }
        if (shows("tablet-same-code")) { Thread.sleep(Getting.READING_MS); mainClock.advanceTimeBy(Getting.READING_MS); waitForIdle(); onNodeWithTag("tablet-same-code").performClick() }
    }
    private fun written(note: Notebook, page: Int, y: Float) = note.copy(updatedAt = note.updatedAt + 1, lastViewedPageId = note.pages[page].id,
        pages = note.pages.mapIndexed { at, each -> if (at == page) each.copy(strokes = each.strokes + SampleLibrary.wave("Pen", .1f, y, .6f, 0xFFAE6140.toInt(), 9f)) else each })

    @Test fun notesComeFromATabletWithACodeOnlyTheFirstTimeAndThenOnlyWhatChanged() {
        SampleTablet(directory).use { tablet -> app {
            onNodeWithTag("get-from-tablet").performClick()
            assertTrue(shows("tablet-dialog"))
            onNodeWithTag("tablet-address").performTextInput("127.0.0.1:${tablet.server.port}")
            onNodeWithTag("tablet-connect").performClick()
            waitFor("the code") { shows("tablet-code") }
            shot("tablet-code"); tablet.compared.countDown(); assertFalse(shows("tablet-unknown"))
            // A tap right as the question comes up does not count, one after reading it does.
            val question = state.getting as Getting.Comparing; runOnIdle { question.shown(); state.sameCode(question) }
            Thread.sleep(500); waitForIdle(); assertTrue(!question.agreed && state.connection == null && tablet.devices.isEmpty())
            agree()
            waitFor("everything is here") { state.connection?.fraction == 1f && state.isKept }
            assertEquals("My tablet", state.library!!.name)
            assertTrue(shows("notebook-Heart") && !shows("notebook-In the trash") && shows("folder-Cardiology") && !shows("tablet-dialog"))
            assertEquals(5, tablet.sent.size); tablet.sent.clear()
            assertTrue(shows("connected") && shows("synced") && !shows("disconnected"))
            // A page, a deletion and a note that is new.
            tablet.share(tablet.notes.filter { it.id != "wide" }.map { if (it.id == "heart") written(it, 1, .5f) else it } + Notebook(id = "new", title = "New"))
            waitFor("the changes") { state.library!!.notebooks.map { it.id }.toSet() == setOf("heart", "map", "new") }
            assertEquals(2, tablet.sent.size)
            tablet.edit("map") { it.copy(deletedAt = 9) }
            waitFor("Trash") { state.library!!.note("map") == null }
            runOnIdle { state.disconnect() }
            waitFor("hung up") { state.connection == null && shows("disconnected") }; Thread.sleep(300)
            assertTrue(shows("synced") && shows("tablet-again")); shot("disconnected")
        }
        tablet.sent.clear()
        // Next time: what was kept shows without the tablet, and nothing of it is sent again.
        app {
            runOnIdle { state.reopen() }
            waitFor("the kept notes") { state.library != null }
            assertEquals(setOf("heart", "new"), state.library!!.notebooks.map { it.id }.toSet())
            waitForIdle(); assertTrue(shows("disconnected") && shows("synced"), "it still says when that was")
            assertEquals(1, state.library!!.note("heart")!!.pages[1].strokes.count { it.brush == "Pen" && it.width == 9f })
            tablet.edit("new") { it.copy(title = "Renamed") }
            connect(tablet)
            assertTrue(tablet.sent.isEmpty() && shows("notebook-Renamed")); assertEquals(1, tablet.asked)
        } }
        assertTrue(directory.walk().none { it.isFile && it.path.contains("/kept/") && "Renamed" in it.readText(Charsets.ISO_8859_1) })
    }

    @Test fun wordsWrittenByHandAreFoundOnceTheTabletReadThem() = SampleTablet(directory).use { tablet -> app(width = 700) {
        connect(tablet)
        assertTrue(shows("connected"), "without the sidebar too")
        onNodeWithTag("search").performTextInput("milk"); waitForIdle(); assertFalse(shows("notebook-Heart"))
        tablet.sent.clear(); tablet.handwriting = mapOf("heart" to mapOf(tablet.notes.first { it.id == "heart" }.pages[1].id to "buy milk")); tablet.share()
        waitFor("found") { shows("notebook-Heart") }
        assertTrue(tablet.sent.isEmpty(), "no page is sent for it"); assertEquals(listOf(2), state.library!!.run { pagesWith(note("heart")!!, "milk") })
        shot("connected-narrow")
        tablet.handwriting = emptyMap(); tablet.share(); waitFor("turned off there") { !shows("notebook-Heart") }
    } }

    @Test fun aNewVersionShowsALabelAndInstallsFromTheDialog() {
        val list = readJson("""{"all":[{"tag_name":"v1.0.59","assets":[{"name":"Folio-Desktop-1.0.59-mac-apple-silicon.dmg","size":3,"digest":"sha256:039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81"}]}]}""").getArray("all")
        var installed = 0
        val source = object : UpdateSource { override fun releases(page: Int) = list; override fun download(update: Update, to: File, onBytes: (Long) -> Unit) = to.writeBytes(byteArrayOf(1, 2, 3)) }
        val installer = object : Installer { override fun prepare(file: File, update: Update, byHand: Boolean) = Prepared.Ready; override fun install() { installed++ }; override fun byHand(file: File) = Unit }
        var left = 0
        for (theme in listOf("light", "dark")) runDesktopComposeUiTest(1180, 820) {
            setContent {
                val scope = windowScope()
                state = remember { DesktopState(workspace, kept, scope, ViewSettings(settings), null, { Updates(ViewSettings(), File(directory, "update"), it, source, "1.0.58", installer, "mac-apple-silicon.dmg") }) }
                DesktopApp(state, HomePreferences(theme = theme), choose, leave = { left++ })
            }
            assertFalse(shows("update-label"))
            open(SampleLibrary.write(directory))
            runOnIdle { state.updates.show() }; waitFor("found") { shows("update-download") }
            shot("update-$theme")
            onNodeWithTag("update-close").performClick(); waitForIdle(); assertTrue(shows("update-label") && !shows("update-dialog")); shot("update-label-$theme")
            onNodeWithTag("update-label").performClick(); onNodeWithTag("update-download").performClick(); waitFor("ready") { shows("update-restart") }
            onNodeWithTag("update-restart").performClick(); waitForIdle()
        }
        assertEquals(2, installed); assertEquals(2, left)
    }

    @Test fun theOpenNoteIsFollowedWhileItIsWritten() = SampleTablet(directory).use { tablet -> app {
        connect(tablet)
        assertFalse(shows("live-mark"))
        tablet.share(live = "heart")
        waitFor("the note opens by itself") { state.notebook?.id == "heart" && shows("page-count") }
        fun ink() = onNodeWithTag("page-0").captureToImage().asSkiaBitmap().let { page -> (0 until page.width).count { page.getColor(it, (page.width * 1.6f * .03f).toInt()) == 0xFFAE6140.toInt() } }
        val before = ink()
        tablet.edit("heart") { written(it, 0, .03f) }
        waitFor("the new stroke is drawn") { ink() > before }
        tablet.edit("heart") { written(it, 2, .5f) }
        waitFor("its page") { onAllNodesWithTag("page-count").fetchSemanticsNodes().single().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text == "3 / 3" }
        shot("following")
        // Turning a page by hand stops it, the button starts it again.
        onNodeWithTag("page-previous").performClick(); waitForIdle()
        assertFalse(state.following)
        onNodeWithTag("page-count").assertTextEquals("2 / 3")
        onNodeWithTag("follow").performClick(); waitForIdle()
        onNodeWithTag("page-count").assertTextEquals("3 / 3")
        onNodeWithTag("viewer-back").performClick(); waitForIdle()
        assertTrue(shows("live-mark") && shows("live")); shot("library-live")
        tablet.edit("heart") { written(it, 1, .5f) }
        onNodeWithTag("notebook-Slides").performClick(); waitForIdle()
        assertTrue(state.notebook?.id == "wide" && !shows("follow"))
        tablet.share(live = "map"); waitFor("told") { state.connection?.live?.first == "map" }
        assertEquals("wide", state.notebook?.id)
        onNodeWithTag("viewer-back").performClick(); onNodeWithTag("live").performClick(); waitForIdle()
        assertTrue(state.following && shows("infinite-canvas"))
        // The tablet stops: the notes stay.
        tablet.close()
        waitFor("the end") { state.connection == null }
        onNodeWithTag("viewer-back").performClick(); waitForIdle()
        assertTrue(shows("tablet-ended") && shows("notebook-Heart"))
    } }

    @Test fun aTabletThatLeavesHalfwayChangesNothingOfWhatIsKept() {
        app { open(SampleLibrary.write(directory, SampleLibrary.notebooks.take(2))) }
        SampleTablet(directory).use { tablet ->
            tablet.compared.countDown()
            app {
                tablet.hold = true
                runOnIdle { state.reopen() }; waitFor("kept") { state.library != null }
                runOnIdle { state.get(FoundTablet("t", "127.0.0.1", tablet.server.port)) }; agree()
                waitFor("connected") { state.connection != null }
                runOnIdle { state.disconnect() }; waitFor("left") { state.connection == null && state.ended.not() }
            }
            app { runOnIdle { state.reopen() }; waitFor("still the file") { state.library?.notebooks?.size == 2 } }
            tablet.hold = false
            app {
                connect(tablet); waitFor("kept") { state.isKept && !File(directory, "kept/library.enc").exists() }
                onNodeWithTag("remove-kept").performClick(); onNodeWithTag("remove-confirm").performClick()
                waitFor("removed") { state.library == null && !state.opening }
                assertEquals(null, state.connection)
            }
        }
        assertFalse(kept.exists); assertEquals(null, vault.key)
    }

    private fun file(name: String, size: Int = 10) = File(directory, name).apply { writeBytes(ByteArray(size)) }

    @Test fun filesGoToTheTabletWithTheirProgressAndResult() = SampleTablet(directory).use { tablet -> app {
        val book = file("Anatomy.pdf", 3_000_000)
        // Without a tablet they wait for one; giving up forgets them.
        runOnIdle { state.dropped(listOf(book)) }; waitForIdle()
        assertTrue(shows("tablet-dialog"))
        onNodeWithTag("tablet-cancel").performClick(); waitForIdle()
        assertTrue(state.uploads.isEmpty())
        runOnIdle { state.dropped(listOf(book)) }
        connect(tablet)
        waitFor("the book") { state.uploads.single().result == Uploaded.Added }
        assertEquals(listOf("Anatomy.pdf 3000000"), tablet.books.toList())
        assertEquals("""{"name":"Anatomy.pdf","as":"book"}""", tablet.abouts.single())
        runOnIdle { state.go(Place.Folder("cardio")); state.send(listOf(file("Plan.docx"), file("photo.png"), file("empty.epub", 0), file("whole.folio")), UploadWay(AddAs.Notebook, editable = true)) }
        waitFor("all") { state.uploads.size == 4 && state.uploads.all { it.result != null } }
        assertEquals(listOf<Uploaded?>(Uploaded.Added, Uploaded.NotTaken, Uploaded.Refused, Uploaded.WholeLibrary), state.uploads.map { it.result })
        assertEquals(listOf("""{"name":"Plan.docx","as":"editable","folder":"cardio"}""", """{"name":"whole.folio","as":"folio","folder":"cardio"}"""), tablet.abouts.drop(1))
        assertTrue(shows("upload-photo.png")); shot("uploads")
        onNodeWithTag("uploads-percent", useUnmergedTree = true).assertTextEquals("100%")
        // One that was refused can be sent again; the others stay in the list.
        onNodeWithTag("upload-retry-empty.epub").performClick(); waitFor("the second try") { state.uploads.size == 4 && state.uploads[2].result == Uploaded.Refused }
        onNodeWithTag("uploads-close").performClick(); waitForIdle()
        assertFalse(shows("uploads")); assertEquals(state.library!!.notebooks.size, 3)
    } }

    @Test fun filesCountAsOneAndKeepTheStartOfTheirName() {
        val sizes = listOf(100, 100, 200).mapIndexed { at, size -> SentFile(file("$at.pdf", size), AddAs.Book, false, null) }
        fun percent() = uploadTotal(sizes).percent
        assertEquals(0, percent()); assertTrue(uploadTotal(sizes).busy)
        sizes[0].result = Uploaded.Added; sizes[1].progress = .5f; assertEquals(37, percent())
        sizes[1].progress = 1f; sizes[2].progress = 1f; assertEquals(99, percent())
        // One that can't be added does not keep the others from being whole.
        sizes[1].result = Uploaded.Added; sizes[2].result = Uploaded.Refused; assertEquals(100, percent())
        assertEquals(listOf(2, 1), uploadTotal(sizes).run { listOf(done, failed) })
        val long = "Algorithmic Trading " + "How to Build Your Own ".repeat(8) + ".pdf"
        assertTrue(sentName(long).startsWith("Algorithmic Trading How") && sentName(long).endsWith(".pdf") && sentName(long).length <= 120)
        assertEquals("short.epub", sentName("short.epub"))
    }

    @Test fun aRightClickBesideEverythingIsAboutThePlace() = SampleTablet(directory).use { tablet -> app {
        connect(tablet)
        waitFor("the notes") { state.library?.notebooks?.isNotEmpty() == true && state.connection?.fraction == 1f }
        runOnIdle { state.show(null); state.go(Place.Library) }; waitForIdle()
        onNodeWithTag("shelf").performMouseInput { rightClick(bottomCenter - Offset(0f, 6f)) }; waitForIdle(); shot("place-menu")
        onNodeWithTag("place-view").performClick(); waitForIdle()
        assertTrue(state.asList); runOnIdle { state.asList = false }; waitForIdle()
        val folder = state.library!!.folders.first { it.parentId == null }
        onNodeWithTag("folder-card-${folder.name}").performMouseInput { rightClick() }; waitForIdle()
        assertFalse(shows("place-view"))
        onNodeWithTag("menu-upload").performClick(); waitForIdle()
        assertTrue(shows("upload-dialog")); assertEquals(folder.id, state.uploadTo)
    } }

    @Test fun anAssistantIsConnectedFromTheSideBar() {
        for ((width, language) in listOf(1180 to "en", 480 to "de")) {
            Locale.setDefault(Locale.forLanguageTag(language)); copied.clear()
            app(if (width == 480) "dark" else "light", width) {
                open(SampleLibrary.write(directory))
                runOnIdle { state.assistants.allow(false); state.assisting = true }; waitForIdle()
                onNodeWithTag("assistant-act").assertIsNotEnabled()
                onNodeWithTag("assistant-read").performClick(); onNodeWithTag("assistant-act").performClick(); waitForIdle()
                assertFalse(state.assistants.suggesting); onNodeWithTag("assistant-suggest").performClick(); waitForIdle(); assertTrue(state.assistants.suggesting && state.assistants.acting)
                assertTrue(state.assistants.reading && state.assistants.acting && !state.assistants.failed)
                shot("assistant-$language")
                for ((way, start) in listOf("any" to "Set up the MCP server of Folio", "claude-code" to "claude mcp add", "codex" to "codex mcp add", "claude-desktop" to "{", "other" to "{")) {
                    onNodeWithTag("assistant-$way").performScrollTo().performClick(); onNodeWithTag("assistant-copy").performScrollTo().performClick(); waitForIdle()
                    assertTrue(copied.last().startsWith(start) && "--mcp" in copied.last(), way)
                }
                shot("assistant-file-$language")
                onNodeWithTag("assistant-read").performScrollTo().performClick(); waitForIdle()
                assertTrue(!state.assistants.reading && !state.assistants.acting && !state.assistants.suggesting, "without reading there is nothing to do either")
                onNodeWithTag("assistant-close").performClick(); waitForIdle(); assertFalse(shows("assistant-dialog"))
            }
        }
    }

    @Test fun anAssistantAddsAFileToTheTablet() = SampleTablet(directory).use { tablet -> app {
        connect(tablet)
        runOnIdle { state.assistants.allow(true, true) }
        fun add(file: File, more: String = ""): JObject {
            val answer = java.util.concurrent.CompletableFuture.supplyAsync { readJson(McpBridge.ask(Assistants.socket(directory), readJson("""{"name":"add_to_tablet","arguments":{"path":"${file.path.replace("\\", "\\\\")}"$more}}"""))) }
            waitFor("the answer") { answer.isDone }
            return answer.get()
        }
        assertFalse(add(file("Anatomy.pdf", 2000), ""","as":"notebook","folder_id":"cardio"""").optBoolean("isError"))
        assertEquals("""{"name":"Anatomy.pdf","as":"notebook","folder":"cardio"}""", tablet.abouts.single())
        for (bad in listOf(file("photo.png"), file("empty.epub", 0), file("whole.folio"), File("relative.pdf"))) assertTrue(add(bad).optBoolean("isError"), bad.name)
        assertEquals(1, tablet.books.count { it.startsWith("Anatomy") })
        runOnIdle { state.assistants.close() }
    } }

    @Test fun uploadingAsksWhatTheFilesBecome() {
        for ((width, language) in listOf(1180 to "en", 480 to "de")) {
            Locale.setDefault(Locale.forLanguageTag(language)); chosen.clear()
            app(width = width) {
                open(SampleLibrary.write(directory))
                runOnIdle { state.go(Place.Folder("med")) }; waitForIdle(); shot("plus-$language")
                onNodeWithTag("upload").performClick(); waitForIdle()
                assertFalse(shows("upload-look"), "only for notebooks")
                onNodeWithTag("upload-notebook").performClick(); waitForIdle(); onNodeWithTag("upload-text").performClick(); shot("upload-$language")
                onNodeWithTag("upload-choose").performClick(); waitForIdle()
                assertEquals(listOf(UploadWay(AddAs.Notebook, true)), chosen.toList()); assertFalse(shows("upload-dialog"))
            }
        }
        assertEquals(listOf(AddAs.Book, AddAs.Notebook, AddAs.Notebook, AddAs.Folio, null), listOf("a.pdf" to AddAs.Folio, "a.PDF" to AddAs.Notebook, "a.pptx" to AddAs.Book, "a.folio" to AddAs.Book, "a.exe" to AddAs.Book).map { (name, way) -> AddAs.of(File(name), way) })
    }

    @Test fun theViewIsRememberedAndDamageToItIsHarmless() {
        val sample = SampleLibrary.write(directory)
        app { open(sample); runOnIdle { state.sort = NoteSort.Name; state.asList = true; state.fold("med") } }
        app { open(sample); assertEquals(Triple(NoteSort.Name, true, setOf("med")), Triple(state.sort, state.asList, state.folded)); runOnIdle { state.removeKept() }; waitFor("removed") { state.library == null }; assertTrue(state.folded.isEmpty()) }
        settings.writeText("sort=\\u00zz")
        app { assertEquals(NoteSort.Edited, state.sort) }
    }

    @Test fun everyLanguageShows() {
        for (language in listOf("es", "pt", "fr", "de", "hi", "zh", "tr")) {
            Locale.setDefault(Locale.forLanguageTag(language))
            app { shot("welcome-$language"); open(SampleLibrary.write(directory)); assertTrue(shows("notebook-Heart")); shot("library-$language"); runOnIdle { state.removeKept() }; waitFor("removed") { state.library == null } }
        }
    }

    @Test fun aFalseTabletGetsNothingWithoutAYesHere() {
        SampleTablet(directory).use { tablet -> app { connect(tablet); waitFor("kept") { state.isKept } } }
        val pairings = kept.tablets().map { it.id }
        SampleTablet(directory, notes = listOf(Notebook(id = "evil", title = "Evil"))).use { fake ->
            fake.compared.countDown()
            app {
                runOnIdle { state.reopen() }; waitFor("the kept notes") { state.library != null }
                val book = File(directory, "private.pdf").apply { writeBytes(ByteArray(1234)) }
                runOnIdle { state.dropped(listOf(book)); state.get(FoundTablet("My tablet", "127.0.0.1", fake.server.port)) }
                waitFor("the code") { shows("tablet-code") || state.connection != null }
                Thread.sleep(2500); waitForIdle()
                assertTrue(fake.books.isEmpty() && state.connection == null && fake.devices.isEmpty(), "nothing before a yes")
                assertTrue(shows("tablet-unknown")); shot("tablet-unknown")
                onNodeWithTag("tablet-cancel").performClick(); waitForIdle()
                assertEquals(3, state.library!!.notebooks.size)
            }
        }
        assertEquals(pairings, kept.tablets().map { it.id })
        app { runOnIdle { state.reopen() }; waitFor("still the real notes") { state.library?.note("heart") != null }; assertEquals(null, state.library!!.note("evil")) }
    }

    @Test fun anAnnouncementNeverHidesAnotherTabletOfThatName() {
        val real = FoundTablet("My tablet", "10.0.0.5", 4000); val fake = FoundTablet("My tablet", "10.0.0.9", 4000)
        assertEquals(listOf(real, fake), listOf(real).found(fake))
        assertEquals(listOf(fake, real.copy(port = 4001)), listOf(real, fake).found(real.copy(port = 4001)))
    }

    private fun mosaic() = org.jetbrains.skia.Surface.makeRasterN32Premul(400, 320).use { surface ->
        val random = kotlin.random.Random(4)
        repeat(8000) { surface.canvas.drawRect(org.jetbrains.skia.Rect.makeXYWH(it % 100 * 4f, it / 100 * 4f, 4f, 4f), org.jetbrains.skia.Paint().apply { color = 0xFF000000.toInt() or random.nextInt(0x1000000) }) }
        surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }
    private fun pictured() = Notebook(id = "n", title = "Pictured", pages = listOf(com.allient.folio.NotebookPage(id = "p",
        images = listOf(com.allient.folio.InkImage(path = File(directory, "p.png").apply { if (!exists()) writeBytes(mosaic()) }.path, x = 0f, y = 0f, width = 1f, height = .5f)))))
    private fun media() = state.library!!.media.listFiles()!!.size

    @Test fun coversShowOnTheCardsAndAnOwnPictureComesFromTheTablet() {
        val picture = File(directory, "cover.png").apply { writeBytes(mosaic()) }
        fun note(id: String) = Notebook(id = id, title = id, updatedAt = 1, pages = listOf(com.allient.folio.NotebookPage(id = "page $id")))
        val notes = listOf(note("Own").copy(coverImage = picture.path), note("Drawn").copy(cover = "art:coffee"), note("Painted").copy(cover = "art:${com.allient.folio.NotebookCovers.PAINTINGS.first()}"), note("Plain"))
        SampleTablet(directory, notes = notes).use { tablet ->
            app {
                connect(tablet); waitFor("kept") { state.isKept }
                for (title in listOf("Own", "Drawn", "Painted")) onNodeWithTag("cover-$title", useUnmergedTree = true).assertExists()
                onNodeWithTag("cover-Plain", useUnmergedTree = true).assertDoesNotExist()
                fun colours(title: String) = onNodeWithTag("cover-$title", useUnmergedTree = true).captureToImage().toPixelMap().let { map -> (1..40).flatMapTo(HashSet()) { x -> (1..40).map { y -> map[map.width * x / 41, map.height * y / 41] } }.size }
                for (title in listOf("Own", "Drawn", "Painted")) waitFor("the picture of $title") { colours(title) > 12 }; shot("covers")
                assertEquals(1, media()); assertEquals(picture.readBytes().toList(), File(state.library!!.notebooks.first { it.title == "Own" }.coverImage).readBytes().toList())
                // Another cover is there at once, and the old picture is not needed.
                tablet.share(notes.map { if (it.id == "Own") it.copy(coverImage = "", updatedAt = 2) else it })
                waitFor("without a cover") { onAllNodesWithTag("cover-Own", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
                runOnIdle { state.disconnect() }
            }
        }
    }

    @Test fun aPictureComesEvenIfItsNoteWasInTrashMeanwhile() {
        val note = pictured(); val other = Notebook(id = "o", title = "Other")
        SampleTablet(directory, notes = listOf(note, other)).use { tablet ->
            tablet.onAsk = { ask -> if (ask == com.allient.folio.link.LinkAsk.FILE) { tablet.onAsk = null; tablet.share(listOf(note.copy(deletedAt = 5), other)) } }
            app {
                connect(tablet); waitFor("Trash") { state.library!!.notebooks.map { it.id } == listOf("o") }; Thread.sleep(500)
                tablet.share(listOf(note, other)); waitFor("it is back with its picture") { state.library!!.notebooks.size == 2 && media() == 1 }
            }
        }
    }

    @Test fun aDamagedKeptPictureIsAskedForAgain() {
        SampleTablet(directory, notes = listOf(pictured())).use { tablet ->
            app { connect(tablet); waitFor("kept") { state.isKept }; assertEquals(1, media()); runOnIdle { state.disconnect() }; waitFor("hung up") { state.connection == null } }
            val piece = File(directory, "kept/notes").listFiles()!!.filter { it.name != "index" }.maxBy { it.length() }
            piece.writeBytes(ByteArray(10))
            app {
                runOnIdle { state.reopen() }; waitFor("the kept notes") { state.library != null }
                assertEquals(0, media()); waitForIdle()
                fun colours() = onNodeWithTag("page-0").captureToImage().asSkiaBitmap().let { page -> (0 until page.width step 4).map { page.getColor(it, 60) }.toSet().size }
                val blank = colours()
                connect(tablet); waitFor("the picture") { media() == 1 }
                runOnIdle { state.show(state.library!!.note("n")) }; waitFor("it is drawn") { colours() > blank }
                waitFor("it is kept again") { piece.length() > 100 }
            }
        }
    }

    @Test fun aFullDiskIsSaidAndLeavesTheKeptNotesWhole() = SampleTablet(directory).use { tablet ->
        val folder = File(directory, "kept/notes")
        app {
            connect(tablet); waitFor("kept") { state.isKept }; Thread.sleep(300)
            folder.setWritable(false)
            // Windows has no folders that can't be written to, so there it can't be tried this way.
            org.junit.Assume.assumeFalse(runCatching { File(folder, "try").run { createNewFile() && delete() } }.getOrDefault(false))
            try {
                tablet.share(tablet.notes + pictured())
                waitFor("it shows") { state.library!!.note("n") != null }
                waitFor("it is said") { state.problem == Res.string.not_kept }
                tablet.edit("heart") { it.copy(title = "Later") }
                waitFor("the connection goes on") { state.library!!.note("heart")!!.title == "Later" }
                runOnIdle { state.disconnect() }; waitFor("hung up") { state.connection == null }
            } finally { folder.setWritable(true) }
        }
        app {
            runOnIdle { state.reopen() }; waitFor("the old notes") { state.library != null }
            assertEquals("Heart", state.library!!.note("heart")!!.title); assertEquals(null, state.library!!.note("n"))
        }
    }

    @Test fun onlyTheTickedPagesAreSaved() = app {
        open(SampleLibrary.write(directory))
        onNodeWithTag("options-Heart").performClick(); onNodeWithTag("menu-pdf-pages").performClick(); waitForIdle()
        onNodeWithTag("pages-save").assertIsNotEnabled()
        onNodeWithTag("tick-0").performClick(); onNodeWithTag("tick-2").performClick(); waitForIdle(); shot("pages-dialog")
        onNodeWithTag("pages-save").performClick()
        waitFor("saved") { state.pdf == null && File(directory, "saved.pdf").exists() }
        assertEquals(listOf<List<Int>?>(listOf(0, 2)), asked); assertFalse(shows("pages-dialog"))
        // The same from the open note.
        onNodeWithTag("notebook-Heart").performClick(); onNodeWithTag("pdf").performClick(); onNodeWithTag("pdf-pages").performClick()
        onNodeWithTag("pages-all").performClick(); onNodeWithTag("pages-save").performClick()
        waitFor("saved again") { state.pdf == null && asked.size == 2 }
        assertEquals(listOf(0, 1, 2), asked[1]); assertEquals(null, state.problem)
    }

    @Test fun aNotebookIsSavedAsAPdf() = app {
        open(SampleLibrary.write(directory))
        onNodeWithTag("notebook-Heart").performClick()
        onNodeWithTag("pdf").performClick(); onNodeWithTag("pdf-notebook").performClick()
        waitFor("saved") { state.pdf == null && File(directory, "saved.pdf").exists() }
        assertEquals(null, state.problem)
        runOnIdle { state.savePdf(state.notebook!!, listOf(0), File(directory, "saved.pdf/x.pdf")) }
        waitFor("it says so") { state.problem != null && state.pdf == null }
    }

    private fun ComposeUiTest.frame(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().size
    private fun notes() = SampleLibrary.notebooks.map { if (it.id == "map") it.copy(favorite = true) else it } + Notebook(id = "square", title = "Square", pageAspect = 1f)

    @Test fun theLibraryIsSortedIntoSectionsFiltersAndPlaces() = app {
        open(SampleLibrary.write(directory, notes()))
        assertTrue(shows("section-notebooks") && shows("section-canvases") && shows("folder-card-Medicine") && !shows("folder-card-Cardiology"))
        onNodeWithTag("filter-canvases").performClick(); waitForIdle()
        assertTrue(shows("notebook-Big map") && !shows("notebook-Heart") && !shows("folder-card-Medicine"))
        onNodeWithTag("filter-all").performClick(); onNodeWithTag("folder-card-Medicine").performClick(); waitForIdle()
        assertTrue(shows("folder-card-Cardiology") && shows("notebook-Heart") && !shows("notebook-Big map"))
        onNodeWithTag("favorites").performClick(); waitForIdle()
        assertTrue(shows("notebook-Big map") && shows("favorite-mark") && !shows("notebook-Heart"))
        // Nothing was opened on the tablet yet: the screen says what to do.
        onNodeWithTag("recent").performClick(); waitForIdle(); assertTrue(shows("empty"))
        onNodeWithTag("folder-all").performClick(); onNodeWithTag("search").performTextInput("zzz"); waitForIdle(); assertTrue(shows("empty"))
        onNodeWithTag("clear-search").performClick(); waitForIdle(); assertTrue(shows("notebook-Heart"))
        onNodeWithTag("sort").performClick(); onNodeWithTag("sort-name").performClick(); waitForIdle()
        assertEquals(NoteSort.Name, state.sort)
        onNodeWithTag("view-list").performClick(); waitForIdle(); assertTrue(shows("notebook-Heart") && shows("notebook-Big map")); shot("list")
    }

    @Test fun everyCardOfASectionHasTheSameFrame() = app {
        open(SampleLibrary.write(directory, notes()))
        // Portrait, wide and square pages.
        val frame = frame("frame-Heart")
        for (title in listOf("Slides", "Square")) assertEquals(frame, frame("frame-$title"), title)
        // The wide page lies whole inside it, with the tile above and below.
        fun colour(y: Float) = onNodeWithTag("frame-Slides", useUnmergedTree = true).captureToImage().asSkiaBitmap().let { it.getColor(it.width * 3 / 4, (it.height * y).toInt()) }
        val tile = com.allient.folio.FolioColors.Tile.toArgb()
        waitFor("its page") { colour(.5f) == -1 }
        assertEquals(listOf(tile, tile), listOf(colour(.08f), colour(.92f)))
    }

    @Test fun aSpineHasTheClothOfTheFolder() {
        val blue = com.allient.folio.home.NoteFolder("f", "Blue", color = "blue")
        val library = OpenLibrary("x", emptyList(), listOf(blue), directory)
        assertEquals(com.allient.folio.home.BookCloth.Blue, library.clothOf(Notebook(id = "a", title = "A", folderId = "f")))
        assertEquals(com.allient.folio.home.BookCloth.clothFor("a"), library.clothOf(Notebook(id = "a", title = "A", folderId = "gone")))
    }

    @Test fun theThemeIsPickedAndKept() = app {
        open(SampleLibrary.write(directory))
        fun ground() = onAllNodes(isRoot()).onLast().captureToImage().asSkiaBitmap().let { it.getColor(4, it.height / 2) }
        val light = ground()
        onNodeWithTag("theme").performClick(); waitForIdle(); onNodeWithTag("theme-dark").performClick(); waitForIdle()
        assertTrue(ground() != light); assertEquals("dark", ViewSettings(settings)["theme"]); shot("library-dark")
        onNodeWithTag("notebook-Heart").performClick(); waitForIdle(); shot("note-dark")
        runOnIdle { state.theme = DesktopTheme.Light; state.show(state.library!!.notebooks.first { it.title == "Big map" }) }; waitForIdle(); shot("canvas-light")
    }

    @Test fun theLanguageIsPickedAndKept() = app {
        onNodeWithTag("language").performClick(); waitForIdle(); onNodeWithTag("language-es").performClick(); waitForIdle()
        onNodeWithTag("language").assertContentDescriptionEquals("Idioma"); shot("welcome-es")
        open(SampleLibrary.write(directory))
        onNodeWithTag("theme").assertContentDescriptionEquals("Tema"); shot("library-es")
        for ((tag, word) in listOf("tr" to "Dil", "zh" to "语言")) { runOnIdle { state.language = tag }; waitForIdle(); onNodeWithTag("language").assertContentDescriptionEquals(word) }
        onNodeWithTag("language").performClick(); waitForIdle(); shot("languages")
        onNodeWithTag("language-system").performClick(); waitForIdle()
        onNodeWithTag("language").assertContentDescriptionEquals("Language"); assertEquals("", ViewSettings(settings)["language"]); assertEquals(Locale.ENGLISH, Locale.getDefault())
    }

    /** A text without its translation would show in English. */
    @Test fun everyLanguageHasEveryText() {
        val texts = File("src/main/composeResources")
        fun names(folder: String) = Regex("<(?:string|plurals) name=\"([^\"]+)\"").findAll(File(texts, "$folder/strings.xml").readText()).map { it.groupValues[1] }.toSet()
        for (language in com.allient.folio.AppLanguages.supported.map { it.tag } - "en") assertEquals(names("values"), names("values-$language"), language)
    }

    @Test fun anEndlessPageStaysBetweenItsSides() {
        val window = androidx.compose.ui.geometry.Size(1000f, 800f); val page = androidx.compose.ui.geometry.Size(600f, 3000f)
        fun at(x: Float, y: Float, size: androidx.compose.ui.geometry.Size = page) = withinWindow(androidx.compose.ui.geometry.Offset(x, y), size, window, 24f).let { it.x to it.y }
        assertEquals(200f to 24f, at(-500f, 900f)); assertEquals(200f to 800f - 3000f - 24f, at(0f, -9000f))
        assertEquals(200f to 24f, at(0f, -50f, androidx.compose.ui.geometry.Size(600f, 300f)))
        assertEquals(24f to -100f, at(90f, -100f, androidx.compose.ui.geometry.Size(2000f, 3000f)))
        val note = SampleLibrary.endless
        app {
            open(SampleLibrary.write(directory, SampleLibrary.notebooks + note))
            assertTrue(shows("notebook-Diary")); shot("library-endless")
            onNodeWithTag("notebook-Diary").performClick(); waitForIdle(); shot("endless")
            val desk = com.allient.folio.FolioColors.Desk.toArgb()
            onNodeWithTag("infinite-canvas").captureToImage().asSkiaBitmap().let { assertEquals(listOf(desk, desk), listOf(it.getColor(3, it.height / 2), it.getColor(it.width - 4, it.height / 2))) }
        }
    }

    @Test fun aNoteHasAMenuThatOnlyReads() = app {
        open(SampleLibrary.write(directory))
        assertFalse(shows("menu-show-in-folder"))
        onNodeWithTag("options-Slides").performClick(); waitForIdle(); shot("menu")
        onNodeWithTag("menu-show-in-folder").performClick(); waitForIdle()
        assertEquals("Cardiology", state.library!!.folders.single { Place.Folder(it.id) == state.place }.name); assertTrue(!shows("notebook-Heart") && shows("notebook-Slides"))
        // It is there already, and a note outside every folder has none to show.
        onNodeWithTag("notebook-Slides").performMouseInput { rightClick() }; waitForIdle()
        assertTrue(shows("menu-open") && !shows("menu-show-in-folder") && state.notebook == null)
        onNodeWithTag("menu-pdf").performClick()
        waitFor("saved without opening it") { state.pdf == null && File(directory, "saved.pdf").exists() }
        assertEquals(null, state.notebook)
        onNodeWithTag("folder-all").performClick(); onNodeWithTag("filter-canvases").performClick(); onNodeWithTag("options-Big map").performClick(); waitForIdle(); assertFalse(shows("menu-show-in-folder"))
        onNodeWithTag("menu-open").performClick(); waitForIdle()
        assertEquals("Big map", state.notebook?.title)
    }

    @Test fun theKeyboardReachesEverythingAndStaysInTheDrawer() = app(width = 480) {
        open(SampleLibrary.write(directory))
        fun focused() = onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) }
        fun tab() { onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.Tab) }; waitForIdle() }
        runOnIdle { state.search() }; waitForIdle()
        val met = List(14) { tab(); focused() }.flatten().toSet()
        assertTrue(met.containsAll(listOf("sort", "view-list", "filter-canvases", "folder-card-Medicine", "notebook-Heart", "options-Heart")), "$met")
        shot("focus")
        onNodeWithTag("folders").performClick(); waitForIdle()
        val inside = List(16) { tab(); focused() }.flatten().toSet()
        assertTrue("recent" in inside && "open-file" in inside && inside.none { it.startsWith("notebook-") || it == "search" }, "$inside")
    }

    @Test fun theDrawerOfANarrowWindowClosesWithEscapeAndAClickBesideIt() = app(width = 480) {
        open(SampleLibrary.write(directory))
        onNodeWithTag("folders").performClick(); waitForIdle(); assertTrue(shows("folder-all")); shot("drawer")
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        assertFalse(shows("folder-all"))
        onNodeWithTag("folders").performClick(); waitForIdle()
        onNodeWithTag("drawer-close").performMouseInput { click(centerRight - androidx.compose.ui.geometry.Offset(20f, 0f)) }; waitForIdle()
        assertTrue(!shows("folder-all") && state.notebook == null)
    }

    @Test fun aNarrowWindowKeepsEverythingAtHand() = app(width = 480) {
        open(SampleLibrary.write(directory))
        assertFalse(shows("folder-all")); shot("narrow")
        onNodeWithTag("folders").performClick(); waitForIdle()
        onNodeWithTag("folder-Medicine").performClick(); waitForIdle()
        assertTrue(!shows("folder-all") && !shows("notebook-Big map"))
        onNodeWithTag("notebook-Heart").performClick(); waitForIdle(); shot("narrow-note")
        for (tag in listOf("viewer-back", "page-next", "zoom-fit", "pdf", "full-screen")) onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.let { assertTrue(it.width > 20 && it.right <= 480, tag) }
        runOnIdle { state.search() }; waitForIdle()
        onNodeWithTag("search").assertIsFocused()
    }

    @Test fun aRefusalAndAMissingTabletLeaveTheNotesAsTheyWere() {
        SampleTablet(directory, allow = false).use { tablet -> tablet.compared.countDown(); app {
            open(SampleLibrary.write(directory)); val before = state.library
            runOnIdle { state.get(FoundTablet("t", "127.0.0.1", tablet.server.port)) }
            waitUntil(timeoutMillis = 10_000) { state.problem == Res.string.link_refused }
            tablet.server.close(); runOnIdle { state.problem = null; state.get(FoundTablet("t", "127.0.0.1", tablet.server.port)) }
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

    @Test fun keptNotesOpenWithoutTheWelcomeBehindThem() {
        app { open(SampleLibrary.write(directory)) }
        for (theme in listOf("light", "dark")) {
            val answer = java.util.concurrent.CountDownLatch(1); vault.asking = answer
            // Folio was closed since: it has to ask for the key again.
            kept = KeptLibrary(File(directory, "kept"), vault)
            app(theme) {
                try {
                    runOnIdle { state.reopen() }; waitFor("the system asking") { state.opening && state.isKept }
                    mainClock.advanceTimeBy(400)
                    shot("opening-$theme")
                    assertTrue(shows("opening") && !shows("get-from-tablet") && !shows("remove-kept"))
                } finally { answer.countDown() }
                waitFor("the notes") { state.library != null && !state.opening }
                assertTrue(shows("notebook-Heart") && !shows("opening"))
            }
        }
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
