package com.allient.folio

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Moving through a book: chapters, the way back after a jump, the pages in small and a page read by parts. */
class ReaderNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var directory: File
    private val settings get() = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
    private var saved: Map<String, *> = emptyMap<String, Any>()
    private val keys = listOf("splitActive", "pdfScroll", "pdfSpread", "pdfCrop", "pdfContentFit", "pdfFitWidth", "pdfMargin", "pdfZoom", "pdfRtl", "gestureTapZones", "hiddenBarTools", "pdfScrollZoom", "epubMargins", "gestureStatus", "pdfNight", "pdfDarken")

    @Before fun setUp() {
        directory = File(context.cacheDir, "reader-navigation").apply { deleteRecursively(); mkdirs() }
        saved = settings.all.filterKeys(keys::contains)
        settings.edit().apply { keys.forEach(::remove) }.commit()
    }
    @After fun tearDown() {
        directory.deleteRecursively()
        settings.edit().apply {
            keys.forEach(::remove)
            saved.forEach { (key, value) -> when (value) { is String -> putString(key, value); is Boolean -> putBoolean(key, value); is Float -> putFloat(key, value); is Set<*> -> putStringSet(key, value.map { it.toString() }.toSet()) } }
        }.commit()
    }

    @Test fun jumpsAndTheWayBackInAPdf() = reading(paper()) {
        assertTrue("Nothing to go back to yet", !shown("reader-way")); picture("bar")
        await("The chapter stands over the line") { said("reader-chapter", "A quiet beginning") }
        jump(11); jump(21); await("Its chapter") { said("reader-chapter", "What follows from it") }
        picture("way"); await("It says where it goes") { any { it.text?.toString() == context.getString(R.string.reader_back_to_page, "11") } }
        click("reader-way-back"); at(11); picture("way-both")
        click("reader-way-back"); at(1)
        assertTrue("The trail ends where it began", !shown("reader-way-back"))
        click("reader-way-forward"); at(11)
        jump(1)
        await("A new jump forgets what was ahead") { shown("reader-way-back") && !shown("reader-way-forward") }
        if (shown("action-next-page")) { click("action-next-page"); at(2) } // A phone has no room for it.
        click("reader-way-back"); at(11)
        click("reader-chapter"); await("The chapter opens the contents") { shown("action-close-contents") }
    }

    @Test fun jumpsAndTheWayBackInAnEpub() = reading(epub()) {
        fun open(chapter: String) { click("reader-contents"); Thread.sleep(700); click(chapter); Thread.sleep(700); click("action-close-contents"); await("Chapter $chapter") { said("reader-chapter", chapter) } }
        await("The first chapter") { said("reader-chapter", "One") }
        open("Two"); open("Three"); picture("epub")
        click("reader-way-back"); await("Back in the second") { said("reader-chapter", "Two") }
        click("reader-way-forward"); await("Forward again") { said("reader-chapter", "Three") }
    }

    /** The line under the page, taken to [page]. */
    private fun jump(page: Int) {
        await("The line moves") { any { it.viewIdResourceName?.endsWith("reader-progress") == true && it.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, android.os.Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, page - 1f) }) } }
        at(page); Thread.sleep(300)
    }

    @Test fun aPageIsFoundAmongAllInSmall() = reading(paper()) {
        click("reader-contents"); click("reader-pages")
        await("The pages show") { shown("reader-page-0") && shown("reader-page-3") }
        Thread.sleep(3_000); picture("pages")
        click("reader-page-3")
        click("reader-contents-full"); Thread.sleep(2_500); picture("pages-full")
        click("reader-page-4"); await("The page has the screen") { !shown("reader-pages-grid") && status().startsWith("5/30") }
        tap(.5f, .5f); await("The bars are back") { shown("reader-way-back") }
        click("reader-way-back"); at(4)
    }

    private fun openPages() { if (!shown("reader-contents")) { tap(.5f, .5f); await("The bars show") { shown("reader-contents") } }; click("reader-contents"); click("reader-pages"); await("The pages show") { shown("reader-page-0") && shown("reader-page-3") }; Thread.sleep(700) }

    /** The page is held first, which is what lifts it. */
    private fun holdAndDrag(from: android.graphics.Rect, to: android.graphics.Rect) {
        val down = SystemClock.uptimeMillis(); val x = from.exactCenterX(); val y = from.exactCenterY()
        touch(MotionEvent.ACTION_DOWN, x, y, down); Thread.sleep(700)
        for (i in 1..20) { Thread.sleep(20); touch(MotionEvent.ACTION_MOVE, x + (to.exactCenterX() - x) * i / 20, y + (to.exactCenterY() - y) * i / 20, down) }
        Thread.sleep(300); picture("pages-held"); touch(MotionEvent.ACTION_UP, to.exactCenterX(), to.exactCenterY(), down); Thread.sleep(500)
    }

    @Test fun aPageHeldAndDraggedChangesItsPlace() = reading(paper()) { book ->
        val store = ReaderStore(context)
        try {
            runBlocking { ReaderWrites.ordered { store.saveAnnotation(com.allient.folio.reader.ReaderAnnotation("order-mark", book.id, com.allient.folio.reader.AnnotationKind.NOTE, "{\"page\":3}", "", "on the fourth", 0, 1)) } }
            fun kept() = store.document(book.id)!!.pageOrder
            openPages()
            val first = bounds("reader-page-0"); val fourth = bounds("reader-page-3")
            drag(fourth.exactCenterX(), fourth.exactCenterY(), fourth.exactCenterX(), fourth.exactCenterY() - 60)
            assertEquals("A drag without holding only scrolls", emptyList<Int>(), kept())
            holdAndDrag(bounds("reader-page-3"), bounds("reader-page-0"))
            await("It is kept") { kept().take(5) == listOf(3, 0, 1, 2, 4) }
            assertEquals("The fourth page stands first", first.left, bounds("reader-page-3").left); picture("pages-moved")
            click("action-close-contents"); at(2) // The page being read stays, and is the second now.
            click("action-previous-page"); at(1)
            assertEquals("The note stays on its page of the file", 3, store.annotations(book.id).single { it.id == "order-mark" }.page)
            openPages(); click("reader-pages-original"); await("The file's order is back") { kept().isEmpty() }; await("And shown") { bounds("reader-page-0").left == first.left }
            click("reader-pages-undo"); await("And that is undone") { kept().take(2) == listOf(3, 0) }
        } finally { store.close() }
    }

    /** The handle lies over the right column: holding it is no holding of the page under it. */
    @Test fun holdingTheFastScrollHandleMovesNoPage() = reading(paper()) { book ->
        val store = ReaderStore(context)
        try {
            openPages(); val page = bounds("reader-page-5")
            drag(page.exactCenterX(), page.exactCenterY(), page.exactCenterX(), page.exactCenterY() - 150)
            val handle = bounds("fast-scroll"); val cells = (0..29).filter { shown("reader-page-$it") }.map { bounds("reader-page-$it") }
            val x = handle.left + 6f; val y = handle.exactCenterY()
            assertTrue("The handle lies over a page: $handle", cells.any { it.contains(x.toInt(), y.toInt()) })
            val down = SystemClock.uptimeMillis(); touch(MotionEvent.ACTION_DOWN, x, y, down); Thread.sleep(700)
            for (i in 1..20) { Thread.sleep(20); touch(MotionEvent.ACTION_MOVE, x, y + 30 * i, down) }
            touch(MotionEvent.ACTION_UP, x, y + 600, down); Thread.sleep(800)
            assertEquals(emptyList<Int>(), store.document(book.id)!!.pageOrder)
        } finally { store.close() }
    }

    @Test fun theSplitViewGetsTheOrderAtOnce() {
        val store = ReaderStore(context); val book = runBlocking { store.importDocument(Uri.fromFile(paper())) }
        try {
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", book.id).putExtra("showReaderControls", true)).use { open ->
                await("The bars show") { shown("reader-contents") }; Thread.sleep(1_000)
                open.onActivity { activity ->
                    val model = androidx.lifecycle.ViewModelProvider(activity)[ReaderViewModel::class.java]
                    model.reorder(com.allient.folio.reader.ReadingOrder(30).moved(3, 0))
                    assertEquals(listOf(3, 0, 1, 2), model.documents.single { it.id == book.id }.pageOrder.take(4))
                }
            }
        } finally { runBlocking { ReaderWrites.ordered { store.deleteDocument(book.id) } }; store.close() }
    }

    @Test fun theOrderOfThePagesIsFollowedInEveryView() {
        // Kept before the reader opens, which writes down the place it is left at.
        val store = ReaderStore(context); val book = runBlocking { store.importDocument(Uri.fromFile(paper())) }
        try {
            for (view in listOf("single", "scroll", "two")) {
                settings.edit().putBoolean("pdfScroll", view == "scroll").putBoolean("pdfSpread", view == "two").commit()
                runBlocking { ReaderWrites.ordered { store.saveDocument(store.document(book.id)!!.copy(locator = "{\"page\":2}", pageOrder = listOf(2, 0, 1) + (3..29))) } }
                ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", book.id).putExtra("showReaderControls", true)).use { open ->
                    at(1); Thread.sleep(1_000)
                    fun shownNow() = sheets(open).let { if (view == "two") it else it.take(1) }
                    assertEquals(view, if (view == "two") listOf(2, 0) else listOf(2), shownNow())
                    // The arrow goes by pages, so two of them are two taps.
                    repeat(if (view == "two") 2 else 1) { click("action-next-page"); at(2 + it) }; Thread.sleep(800)
                    assertEquals("$view, turned", if (view == "two") listOf(1, 3) else listOf(0), shownNow())
                }
            }
        } finally { runBlocking { ReaderWrites.ordered { store.deleteDocument(book.id) } }; store.close() }
    }
    /** The pages of the file on the screen, from the top and the left. */
    private fun sheets(open: ActivityScenario<ReaderActivity>): List<Int> {
        val found = mutableListOf<Triple<Int, Int, Int>>()
        fun walk(view: android.view.View) {
            if (view is PdfPageReaderView && view.isShown) { val at = IntArray(2); view.getLocationOnScreen(at); if (at[1] + view.height > 200) found += Triple(at[1], at[0], view.shownPage) }
            (view as? android.view.ViewGroup)?.let { group -> repeat(group.childCount) { walk(group.getChildAt(it)) } }
        }
        open.onActivity { walk(it.window.decorView) }
        return found.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
    }

    // As in NeoReader: down the left column, down the right one, then the next page; the left side goes back the same way.
    @Test fun anArticleIsReadPartByPart() = reading(paper()) { book ->
        click("reader-format"); await("The row shows") { shown("reader-parts-article") }; picture("row")
        click("reader-parts-article"); await("The page shows") { shown("parts-page") }; picture("article")
        click("parts-close"); await("The x leaves it as it was") { !shown("parts-page") }; assertEquals(null, settings.getString("parts.${book.id}", null))
        click("reader-parts-article"); click("parts-done"); Thread.sleep(500)
        assertEquals("0.5|0.5|Columns", settings.getString("parts.${book.id}", null))
        await("The first part") { status() == "1/30 (1/4)" }; Thread.sleep(1_000); picture("part-1")
        for (step in 2..4) { tap(.95f, .5f); await("Part $step") { status() == "1/30 ($step/4)" }; if (step < 4) { Thread.sleep(700); picture("part-$step") } }
        tap(.95f, .5f); await("The next page from its first part") { status() == "2/30 (1/4)" }
        tap(.05f, .5f); await("And back to the last one") { status() == "1/30 (4/4)" }
        tap(.5f, .5f); click("reader-format"); click("reader-parts-off"); click("reader-close-display"); tap(.5f, .5f)
        await("The whole page again") { status() == "1/30" }
        assertEquals(null, settings.getString("parts.${book.id}", null))
    }

    // As in NeoReader: what is read is framed on the page, by its corners, for every page or for each side.
    @Test fun whatIsReadIsFramedOnThePage() = reading(paper()) { book ->
        fun kept() = com.allient.folio.reader.PageParts.of(settings.getString("parts.${book.id}", null))!!
        click("reader-format"); click("reader-parts-comic"); await("The page shows") { shown("parts-page") }; Thread.sleep(1_000); picture("comic"); val page = bounds("parts-page")
        // The words start 5 % in or more: the corner is taken from where it stands, up at the left, to a fifth and a quarter of the page.
        val frame = PdfReaderSession(File(book.path)).use { it.contentBounds(0) }
        drag(page.left + page.width() * frame.left, page.top + page.height() * frame.top, page.left + page.width() * .3f, page.top + page.height() * .25f); picture("framed")
        click("parts-done"); await("The first part") { status().startsWith("1/30 (1/") }
        val area = kept().area!!; assertEquals(.3f, area.left, .03f); assertEquals(.25f, area.top, .03f); assertEquals("The far corner stays", frame.right, area.right, .01f); assertEquals("RowsFromRight", kept().order.name)
        Thread.sleep(700); picture("framed-part")
        tap(.5f, .5f); click("reader-format"); click("reader-parts-custom"); click("reader-parts-area-sides"); await("Both sides show") { shown("parts-page-beside") }; Thread.sleep(500); picture("sides")
        val beside = bounds("parts-page-beside")
        drag(beside.left + beside.width() * area.left, beside.exactCenterY() * 1.02f, beside.left + beside.width() * .15f, beside.exactCenterY() * 1.02f)
        click("parts-done"); Thread.sleep(500)
        assertEquals("The odd pages keep theirs", area.left, kept().areaOn(0)!!.left, .002f); assertEquals(.15f, kept().areaOn(1)!!.left, .03f)
        tap(.5f, .5f); click("reader-format"); click("reader-parts-custom"); click("parts-reset"); click("parts-done"); Thread.sleep(500)
        assertEquals("0.5||Columns", settings.getString("parts.${book.id}", null))
    }

    @Test fun ownPartsAreChosenOnThePage() = reading(paper()) { book ->
        click("reader-format"); click("reader-parts-custom")
        await("The page shows") { shown("parts-page") }
        click("parts-3-2"); click("parts-order-RowsFromRight"); Thread.sleep(700); picture("custom")
        click("parts-2-1")
        val page = bounds("parts-page")
        drag(page.exactCenterX(), page.exactCenterY() * 1.05f, page.exactCenterX() - page.width() * .15f, page.exactCenterY() * 1.05f)
        picture("dragged")
        click("parts-done"); Thread.sleep(500)
        val stored = com.allient.folio.reader.PageParts.of(settings.getString("parts.${book.id}", null))!!
        assertEquals(1, stored.across.size); assertTrue("The line moved: ${stored.across}", stored.across[0] in .2f..0.45f); assertEquals("RowsFromRight", stored.order.name)
        await("A tall column is read in windows") { Regex("1/30 \\(1/[4-9]\\)").matches(status()) }
        Thread.sleep(700); picture("column")
    }

    // As in NeoReader: the page stays in sight while a person goes from one result to the next, and the list is one tap away.
    @Test fun whatWasFoundIsGoneThroughInAPdf() = reading(paper()) {
        find("line number 48"); await("Two on every page") { any { it.text?.toString() == "60 matches" } }; picture("found")
        click("reader-result-2")
        await("The second page, with the bar over it") { status() == "2/30" && said("reader-search-place", "3 of 60") }; Thread.sleep(700); picture("hit")
        click("reader-search-next"); click("reader-search-next"); await("On to the next page") { status() == "3/30" && said("reader-search-place", "5 of 60") }
        click("reader-search-previous"); await("And back") { status() == "2/30" }
        click("reader-search-list"); await("The list is still there") { shown("reader-result-3") }
        click("reader-result-1"); await("The first page") { status() == "1/30" && said("reader-search-place", "2 of 60") }
        click("reader-search-close"); await("It ends") { !shown("reader-search-bar") }
        if (!shown("reader-search")) { tap(.5f, .5f); await("The bars show") { shown("reader-search") } }
        click("reader-search"); await("What was found is still there") { shown("reader-result-0") }; picture("search-clear")
        click("reader-search-clear"); await("The X empties it") { !shown("reader-result-0") && !shown("reader-search-clear") && shown("reader-search-field") }
        click("reader-panel-close"); await("The panel closes and the bars are back") { !shown("reader-search-field") && shown("reader-search") }
        find("nothing like this"); await("Nothing") { any { it.text?.toString() == "0 matches" } || !shown("reader-result-0") }
    }

    @Test fun lookingThroughResultsIsOneJump() = reading(paper()) {
        find("line number 48"); click("reader-result-4"); await("Page 3") { status() == "3/30" }
        repeat(4) { click("reader-search-next"); Thread.sleep(150) }
        await("Page 5") { status() == "5/30" }
        tap(.5f, .5f); await("The bar is with the others") { shown("reader-search-bar") && shown("reader-way-back") }; picture("hit-bars")
        click("reader-way-back"); at(1)
        assertTrue("One step was all of it", !shown("reader-way-back"))
    }

    @Test fun whatWasFoundIsGoneThroughInAnEpub() = reading(epub()) {
        find("Paragraph 7 of"); await("One in each chapter") { shown("reader-result-2") }
        click("reader-result-0"); await("The first") { said("reader-search-place", "1 of 3") }; Thread.sleep(700); picture("epub-hit")
        click("reader-search-next"); click("reader-search-next"); await("The last") { said("reader-search-place", "3 of 3") }
        Thread.sleep(500); tap(.5f, .5f); await("In the third chapter") { said("reader-chapter", "Three") }
    }

    @Test fun aWordFoundByPartsShowsItsPart() = reading(paper()) {
        click("reader-format"); click("reader-parts-article"); click("parts-done"); Thread.sleep(500)
        find("Right column of page 3, line number 40"); click("reader-result-0")
        await("The lower part of the right column") { status() == "3/30 (4/4)" }
    }

    @Test fun tapsDoWhatThePersonChose() {
        // Gestures has to be in sight, at any width of the bar.
        settings.edit().putStringSet("hiddenBarTools", setOf("Laser", "Notebook", "Note", "Select", "Listen", "Eraser", "Undo/Redo")).commit()
        tapsAreChosen()
    }

    private fun tapsAreChosen() = reading(paper()) {
        val gestures = { click("reader-gestures"); await("The zones show") { shown("tap-zones-corner") } }
        fun leave() { instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); await("The panel is gone") { !shown("tap-zones-corner") }; Thread.sleep(400) }
        gestures(); picture("zones"); click("tap-zones-corner"); leave(); tap(.5f, .5f)
        tap(.05f, .85f); await("The lower left goes on") { status() == "2/30" }
        tap(.5f, .85f); await("The bottom too") { status() == "3/30" }
        tap(.95f, .15f); await("The top goes back") { status() == "2/30" }
        tap(.5f, .5f); await("The middle shows the bars") { shown("reader-gestures") }
        gestures(); click("tap-zones-own"); await("The squares show") { shown("tap-square-8") }
        click("tap-square-3"); Thread.sleep(300); picture("own-zones"); click("tap-zones-done"); await("The dialog is gone") { shown("tap-zones-corner") }; leave()
        assertEquals("PMNMMNPMN", settings.getString("gestureTapZones", null))
        tap(.5f, .5f); tap(.1f, .5f); await("The left shows the bars now") { shown("reader-gestures") }
        gestures(); click("tap-zones-sides"); leave(); assertEquals("", settings.getString("gestureTapZones", null))
        gestures(); click("reader-gesture-side-gestures"); picture("gestures-reading"); leave(); tap(.5f, .5f)
        tap(.95f, .5f); Thread.sleep(600); assertEquals("Taps turn nothing while they are off", "2/30", status())
        tap(.5f, .5f); gestures(); click("reader-gesture-side-gestures"); leave()
        tap(.5f, .5f); await("Read") { status() == "2/30" }
        tap(.5f, .08f); assertEquals("Folio's own way does nothing there", "2/30", status())
        tap(.05f, .5f); await("The side goes back") { status() == "1/30" }
    }

    // As in NeoReader: Fit Width fills the screen from the top, and a tap shows the next screen of the page before the next page.
    @Test fun aPageOfFitWidthIsReadScreenByScreen() = looking(fit = true, width = true) {
        val first = screen("screen-1"); assertTrue("Words at the top: ${first.top}", first.atTop)
        val onPageOne = steps("1/30"); assertTrue("The page has more than one screen", onPageOne > 1)
        Thread.sleep(700); val second = screen("screen-page-2"); assertTrue("The next page starts at its top: ${second.top}", second.atTop)
        tap(.05f, .5f); assertEquals("1/30", status()); Thread.sleep(700); screen("screen-back")
        for (i in 2..onPageOne) { tap(.05f, .5f); assertEquals("1/30", status()) }
        Thread.sleep(400); val again = screen("screen-start"); assertEquals("Back at the start", first.top.toFloat(), again.top.toFloat(), 3f)
        tap(.05f, .5f); assertEquals("Nothing before the first page", "1/30", status())
    }

    @Test fun aZoomedPageIsReadScreenByScreenToo() = looking(zoom = 1.5f) {
        screen("zoom-1")
        assertTrue("The page has more than one screen", steps("1/30") > 1)
        Thread.sleep(700); screen("zoom-page-2")
        tap(.05f, .5f); assertEquals("1/30", status()); tap(.05f, .5f); assertEquals("And up in it", "1/30", status())
    }

    @Test fun fitScreenShowsTheWholePageFromTheTop() = looking(fit = true) {
        val shown = screen("fit-screen"); assertTrue("Words at the top: ${shown.top}", shown.atTop)
        tap(.95f, .5f); await("One page at a time") { status() == "2/30" }; tap(.05f, .5f); await("And back") { status() == "1/30" }
    }

    @Test fun aWordFoundIsBroughtOnTheScreen() = looking(fit = true, width = true) {
        find("Sentence 39 of page 3"); click("reader-result-0"); await("Its page") { status() == "3/30" }; Thread.sleep(1_200)
        assertTrue("The mark is in sight", yellow(screen("screen-hit").picture))
    }

    @Test fun aTapScrollsByAScreen() = looking(fit = true, width = true, scroll = true) {
        tap(.95f, .5f); Thread.sleep(700); screen("scroll-2"); assertEquals("Still in the first page", "1/30", status())
        steps("1/30")
    }

    @Test fun anEpubStartsAtTheTop() = reading(epub()) {
        click("reader-format"); picture("epub-format"); click("reader-close-display"); tap(.5f, .5f); Thread.sleep(1_200); screen("epub-top")
        tap(.95f, .5f); Thread.sleep(900)
        val shown = screen("epub-page-2"); assertTrue("Words at the top: ${shown.top}", shown.atTop)
    }

    /** The prose, seen as these choices of Display show it, with the bars away. */
    private fun looking(fit: Boolean = false, width: Boolean = false, scroll: Boolean = false, zoom: Float = 1f, block: () -> Unit) {
        settings.edit().putBoolean("pdfContentFit", fit).putBoolean("pdfFitWidth", width).putBoolean("pdfScroll", scroll).putFloat("pdfZoom", zoom).putFloat("pdfScrollZoom", 1f).commit()
        reading(prose()) { tap(.5f, .5f); await("The line under the page") { status() == "1/30" }; Thread.sleep(1_000); block() }
    }

    // The buttons of Display, Page, pressed one after another; a red box on the page tells what each did to it.
    @Test fun everyWayToSeeAPageGoesAndComesBack() = reading(prose(box = 300f)) {
        tap(.5f, .5f); Thread.sleep(700); val whole = red("format-whole")
        press("reader-zoom-in"); assertEquals("A quarter bigger", whole.width() * 1.25f, red("format-in").width().toFloat(), 4f)
        press("reader-zoom-out"); assertEquals("As it was", whole, red("format-out")); press("reader-zoom-out"); assertEquals("Never smaller than the page", whole, red("format-out-2"))
        press("reader-fit-screen"); val fitted = red("format-fit-screen"); assertTrue("Without its margins it is bigger", fitted.width() > whole.width())
        press("reader-fit-width"); val wide = (1..4).firstNotNullOfOrNull { box("format-fit-width") ?: null.also { tap(.95f, .5f); Thread.sleep(500) } }
        assertEquals("On a screen of the same page", "1/30", status()); assertTrue("The words fill the width: $wide", wide!!.width() >= fitted.width())
        press("reader-reset"); assertEquals("Reset is the page as it is", whole, red("format-reset"))
        arm("reader-marquee-crop"); around(whole); click("Apply crop"); assertTrue("Only the area shows", red("format-crop").width() > whole.width() * 2)
        tap(.95f, .5f); await("In every page") { status() == "2/30" }; assertTrue(red("format-crop-2").width() > whole.width() * 2)
        press("reader-reset"); assertEquals(whole, red("format-crop-reset"))
        press("reader-ltr"); tap(.95f, .5f); await("Two pages on") { status() == "3/30" || status() == "4/30" }; val left = status()
        press("reader-rtl"); tap(.05f, .5f); await("The left side goes on") { status() != left }; tap(.95f, .5f); await("The right side goes back") { status() == left }
        press("reader-single-page"); assertEquals(whole, red("format-single"))
    }

    @Test fun anAreaChosenFillsTheScreenInOnePageAndInTwo() = reading(prose(box = 300f)) { areaFills("reader-single-page"); areaFills("reader-ltr") }

    @Test fun anAreaChosenFillsTheScreenInTheScroll() = reading(prose(box = 300f)) { areaFills("reader-scrolling-view") }

    // The screen then begins in the page before.
    @Test fun anAreaAtThePagesTopFillsTheScreenInTheScroll() = reading(prose(box = 600f)) { areaFills("reader-scrolling-view") }

    @Test fun backLeavesTheChoiceOfAnArea() = reading(prose(box = 300f)) {
        tap(.5f, .5f); Thread.sleep(700); val whole = red("area-whole")
        arm("reader-marquee-zoom"); instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        await("The bars are back") { shown("reader-format") }; click("reader-close-display"); tap(.5f, .5f); Thread.sleep(500)
        around(whole); assertEquals("A drag is a drag again", whole.width(), red("area-back").width())
    }

    private fun areaFills(view: String) {
        press(view, "reader-reset"); tap(.95f, .5f); Thread.sleep(700)
        arm("reader-marquee-zoom"); Thread.sleep(700); val before = red("$view-armed"); around(before)
        Thread.sleep(700); val after = red("$view-area"); val shot = instrumentation.uiAutomation.takeScreenshot()
        assertTrue("$view: it is bigger: $before, $after", after.width() > before.width() * 2)
        assertEquals("$view: in the middle: $after", shot.width / 2f, after.exactCenterX(), shot.width * .02f); assertEquals("$view: in the middle: $after", shot.height / 2f, after.exactCenterY(), shot.height * .03f)
        tap(.5f, .5f); await("The bars alone") { shown("reader-format") }; assertTrue("The card does not come back with them", !shown("reader-close-display")); tap(.5f, .5f)
    }
    private fun arm(id: String) { if (!shown("reader-format")) { tap(.5f, .5f); await("The bars show") { shown("reader-format") } }; click("reader-format"); reach(id); Thread.sleep(1_200) }
    private fun press(vararg ids: String) {
        if (!shown("reader-format")) { tap(.5f, .5f); await("The bars show") { shown("reader-format") } }
        click("reader-format"); ids.forEach { reach(it); Thread.sleep(300) }; click("reader-close-display"); Thread.sleep(300); tap(.5f, .5f); Thread.sleep(900)
    }
    /** A button of the Display card, which scrolls where the screen is low. */
    private fun reach(id: String) {
        await("The card shows") { shown("reader-close-display") }; Thread.sleep(400)
        for (action in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) for (i in 1..4) {
            if (shown(id)) break
            any { it.isScrollable && it.performAction(action) }; Thread.sleep(500)
        }
        click(id)
    }
    private fun around(box: android.graphics.Rect) = drag(box.left - 20f, box.top - 20f, box.right + 20f, box.bottom + 20f)
    private fun red(name: String) = box(name) ?: throw AssertionError("$name: the box is not in sight")
    private fun box(name: String): android.graphics.Rect? {
        picture(name); Thread.sleep(500)
        val shot = instrumentation.uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        val row = IntArray(shot.width); val box = android.graphics.Rect(shot.width, shot.height, 0, 0)
        for (y in 0 until shot.height) { shot.getPixels(row, 0, shot.width, 0, y, shot.width, 1); for (x in row.indices) { val c = row[x]; if ((c shr 16 and 255) > 180 && (c shr 8 and 255) < 60 && (c and 255) < 60) box.union(x, y) } }
        return box.takeUnless { it.isEmpty }
    }

    @Test fun theDisplayCardStandsInTheMiddle() = reading(paper()) {
        click("reader-format"); await("The card shows") { shown("reader-display") }; picture("display")
        val card = android.graphics.Rect(); any { (it.viewIdResourceName?.endsWith("reader-display") == true).also { found -> if (found) it.getBoundsInScreen(card) } }
        assertEquals("As much room at both sides: $card", card.left.toFloat(), (context.resources.displayMetrics.widthPixels - card.right).toFloat(), 2f)
        click("reader-panel-contrast")
        for ((name, kept) in listOf("dark" to "on", "sepia" to "sepia", "light" to "off")) { click("reader-$name"); Thread.sleep(700); picture("display-$name"); assertEquals(kept, settings.getString("pdfNight", null))
            val paper = instrumentation.uiAutomation.takeScreenshot().let { it.getPixel(it.width / 2, it.height / 6) and 0xFFFFFF }
            assertTrue("$name shows on the page: ${Integer.toHexString(paper)}", when (name) { "dark" -> paper and 255 < 64; "sepia" -> paper == 0xF4E8D0; else -> paper == 0xFFFFFF }) }
        click("reader-page-theme-auto"); Thread.sleep(300); assertEquals("auto", settings.getString("pdfNight", null)); click("reader-panel-split-view"); picture("display-split")
        tap(.5f, .2f); await("A tap on the page puts it away") { !shown("reader-display") }
    }

    // Each page has other margins, so Fit Width trims and draws each at another size: what was prepared must be for that size.
    @Test fun aPageTurnedShowsAtOnce() { for (night in listOf("light", "dark")) {
        settings.edit().putBoolean("pdfContentFit", true).putBoolean("pdfFitWidth", true).putString("pdfNight", night).putInt("pdfDarken", 12).commit()
        reading(prose(uneven = true)) {
            tap(.5f, .5f); Thread.sleep(2_000)
            val blank = turned(12) { tap(.95f, .5f); Thread.sleep(if (it % 4 == 0) 900 else 350) }
            android.util.Log.i("FMT", "$night: frames without a picture, page by page: $blank")
            assertTrue("$night: no page is blank before it shows: $blank", blank.values.all { it == 0 })
        }
    } }

    /** For each page [turn] shows, the frames drawn before its picture was there. */
    private fun turned(times: Int, turn: (Int) -> Unit): Map<Int, Int> {
        val blank = sortedMapOf<Int, Int>(); var on = true
        fun find(view: android.view.View): PdfPageReaderView? = view as? PdfPageReaderView ?: (view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        fun field(name: String) = PdfPageReaderView::class.java.getDeclaredField(name).apply { isAccessible = true }
        val picture = field("bitmap"); val left = field("leaving"); val number = field("page")
        instrumentation.runOnMainSync {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first()
            val view = find(activity.window.decorView)!!
            view.viewTreeObserver.addOnDrawListener { if (on) { val page = number.getInt(view) + 1; blank[page] = (blank[page] ?: 0) + if (picture.get(view) == null && left.get(view) == null) 1 else 0 } }
        }
        repeat(times) { turn(it) }; on = false
        return blank
    }

    private class Screen(val picture: android.graphics.Bitmap, val top: Int) { val atTop get() = top < 40 * InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density }

    /** The screen as it is, with the first row that holds words. */
    private fun screen(name: String): Screen {
        picture(name)
        val shot = instrumentation.uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        val row = IntArray(shot.width)
        val top = (0 until shot.height).first { y -> shot.getPixels(row, 0, shot.width, 0, y, shot.width, 1); row.count { android.graphics.Color.luminance(it) < .25f } > 6 }
        return Screen(shot, top)
    }

    private fun yellow(shot: android.graphics.Bitmap): Boolean {
        val pixels = IntArray(shot.width * shot.height); shot.getPixels(pixels, 0, shot.width, 0, 0, shot.width, shot.height)
        return pixels.count { (it shr 16 and 255) > 200 && (it shr 8 and 255) > 180 && (it and 255) < 190 } > 200
    }

    /** Taps forward until the page turns and says how many screens the page had. */
    private fun steps(page: String): Int {
        for (count in 1..12) { tap(.95f, .5f); if (status() != page) return count; Thread.sleep(300); picture("step-$count") }
        throw AssertionError("The page never turns")
    }

    @Test fun aCoverStandsAloneInTwoPages() = reading(paper()) { book ->
        click("reader-format"); click("reader-ltr"); await("It is offered with two pages") { shown("reader-cover-alone") }
        click("reader-cover-alone"); Thread.sleep(1_500); picture("cover")
        assertTrue("It is kept with the book", settings.getBoolean("cover.${book.id}", false))
        click("reader-close-display"); tap(.5f, .5f); await("The cover") { status() == "1/30" }
        tap(.95f, .5f); await("Pages two and three") { status() == "2/30" }; Thread.sleep(700); picture("pair")
        tap(.95f, .5f); await("Four and five") { status() == "4/30" }
        tap(.52f, .5f); await("Where the pages meet is the middle") { shown("reader-format") }; tap(.5f, .5f); assertEquals("4/30", status())
        tap(.05f, .5f); tap(.05f, .5f); await("The cover again") { status() == "1/30" }
        // Close to where the empty place and the cover meet, at both sides: no dead band.
        for (x in listOf(.35f, .495f, .505f)) { tap(x, .5f); await("The bars at $x") { shown("reader-format") }; tap(.55f, .5f) }
        tap(.55f, .5f); click("reader-format"); click("reader-cover-alone"); click("reader-close-display"); tap(.5f, .5f)
        tap(.95f, .5f); await("One and two were together") { status() == "3/30" }
    }

    @Test fun anotherBookOpensFromTheReader() {
        val store = ReaderStore(context); val other = runBlocking { store.importDocument(Uri.fromFile(epub())) }
        try {
            reading(paper()) {
                click("reader-more"); click("reader-open-another"); await("The other book is offered") { shown("reader-book-choice-${other.id}") }; picture("books")
                click("reader-book-choice-${other.id}")
                await("It opens") { said("reader-chapter", "One") }
            }
        } finally { runBlocking { ReaderWrites.ordered { store.deleteDocument(other.id) } }; store.close() }
    }

    private fun find(words: String) {
        if (!shown("reader-search")) { tap(.5f, .5f); await("The bars show") { shown("reader-search") } }
        click("reader-search"); await("The field shows") { shown("reader-search-field") }
        var field: AccessibilityNodeInfo? = null
        await("It takes words") { any { it.isEditable.also { yes -> if (yes) field = it } } }
        field!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, words) })
        Thread.sleep(300); click("reader-search-find")
    }

    private fun at(page: Int) = await("Page $page") { any { "$page / 30" == it.text?.toString() || "Page $page of 30" == it.contentDescription?.toString() } }

    private fun said(id: String, words: String) = any { it.viewIdResourceName?.endsWith(id) == true && words == it.text?.toString() }

    /** The line under the page: `5/30`, or `5/30 (2/4)` by parts. */
    private fun status(): String { var found = ""; any { node -> node.text?.toString()?.takeIf { Regex("\\d+/30( \\(\\d+/\\d+\\))?").matches(it) }?.let { found = it } != null }; return found }

    private fun bounds(id: String): android.graphics.Rect {
        val box = android.graphics.Rect()
        await("$id is there") { any { (it.viewIdResourceName?.endsWith(id) == true).also { found -> if (found) it.getBoundsInScreen(box) } } }
        return box
    }

    private fun touch(action: Int, x: Float, y: Float, down: Long) = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).also {
        it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle()
    }

    private fun tap(x: Float, y: Float) {
        Thread.sleep(400)
        val size = instrumentation.uiAutomation.takeScreenshot(); val down = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, size.width * x, size.height * y, down); Thread.sleep(40); touch(MotionEvent.ACTION_UP, size.width * x, size.height * y, down)
        Thread.sleep(400)
    }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val down = SystemClock.uptimeMillis(); touch(MotionEvent.ACTION_DOWN, fromX, fromY, down)
        for (i in 1..20) { Thread.sleep(16); touch(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / 20, fromY + (toY - fromY) * i / 20, down) }
        touch(MotionEvent.ACTION_UP, toX, toY, down); Thread.sleep(300)
    }

    /** Kept only when asked for (`-e pictures true`), to look at. */
    private fun picture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("pictures") != "true") return
        Thread.sleep(500)
        File(context.cacheDir, "translate-nav-$name.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun click(id: String) {
        var node: AccessibilityNodeInfo? = null
        await("$id is there") { any { (it.viewIdResourceName?.endsWith(id) == true || it.text?.toString() == id).also { found -> if (found) node = it } } }
        // A row of a menu has its tag on the box around it.
        val target = node!!.let { found -> if (found.isClickable) found else (0 until found.childCount).mapNotNull(found::getChild).firstOrNull { it.isClickable } ?: found.parent?.takeIf { it.isClickable } ?: found }
        assertTrue("$id takes a tap", target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun shown(id: String) = any { it.viewIdResourceName?.endsWith(id) == true }

    private fun any(test: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun look(node: AccessibilityNodeInfo?): Boolean = node != null && (test(node) || (0 until node.childCount).any { look(node.getChild(it)) })
        return automation.windows.any { look(it.root) }
    }

    private fun await(what: String, millis: Long = 10_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + millis
        while (!condition()) { assertTrue(what, SystemClock.uptimeMillis() < deadline); Thread.sleep(100) }
    }

    private fun reading(file: File, block: (com.allient.folio.reader.ReaderDocument) -> Unit) {
        val store = ReaderStore(context)
        val book = runBlocking { store.importDocument(Uri.fromFile(file)) }
        try {
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", book.id).putExtra("showReaderControls", true)).use {
                await("The bars show") { shown("reader-contents") }
                Thread.sleep(2_000)
                block(book)
                it.onActivity { activity -> assertEquals(false, activity.isFinishing) }
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(book.id) } }
            store.close()
        }
    }

    /** Thirty pages of prose in large letters, with the margins of a printed book, and a red [box] so high in each. */
    private fun prose(box: Float? = null, uneven: Boolean = false) = File(directory, "prose.pdf").also { file ->
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
        PDDocument().use { book ->
            for (number in 1..30) {
                val page = PDPage(PDRectangle(432f, 648f)); book.addPage(page)
                PDPageContentStream(book, page).use { content ->
                    if (box != null) { content.setNonStrokingColor(230, 20, 20); content.addRect(150f, box, 60f, 40f); content.fill(); content.setNonStrokingColor(0, 0, 0) }
                    content.beginText(); content.setFont(PDType1Font.TIMES_ROMAN, 11f); content.setLeading(13f); content.newLineAtOffset(72f, 575f)
                    for (line in 1..40) { content.showText("Sentence $line of page $number goes on to the end of its line${if (uneven) " and then".repeat(number % 3) else ""}."); content.newLine() }
                    content.endText()
                }
            }
            book.save(file)
        }
    }

    /** Thirty pages in two columns, with chapters on pages 1, 11 and 21. */
    private fun paper() = File(directory, "paper.pdf").also { file ->
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
        PDDocument().use { book ->
            val outline = PDDocumentOutline(); book.documentCatalog.documentOutline = outline
            for (number in 1..30) {
                val page = PDPage(PDRectangle(600f, 850f)); book.addPage(page)
                PDPageContentStream(book, page).use { content ->
                    listOf(60f to "Left", 315f to "Right").forEach { (x, side) ->
                        content.beginText(); content.setFont(PDType1Font.TIMES_ROMAN, 11f); content.setLeading(15f); content.newLineAtOffset(x, 780f)
                        for (line in 1..48) { content.showText("$side column of page $number, line number $line"); content.newLine() }
                        content.endText()
                    }
                }
                if (number % 10 == 1) outline.addLast(PDOutlineItem().apply { title = listOf("A quiet beginning", "The middle of the matter", "What follows from it")[number / 10]; setDestination(page) })
            }
            book.save(file)
        }
    }

    private fun epub() = File(directory, "chapters.epub").also { file ->
        val names = listOf("One", "Two", "Three")
        ZipOutputStream(file.outputStream()).use { zip ->
            val type = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = type.size.toLong(); crc = CRC32().apply { update(type) }.value })
            zip.write(type); zip.closeEntry()
            (mapOf(
                "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                "EPUB/package.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">chapters-test</dc:identifier><dc:title>Chapters</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">2026-01-01T00:00:00Z</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>${names.joinToString("") { """<item id="$it" href="$it.xhtml" media-type="application/xhtml+xml"/>""" }}</manifest><spine>${names.joinToString("") { """<itemref idref="$it"/>""" }}</spine></package>""",
                "EPUB/nav.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol>${names.joinToString("") { """<li><a href="$it.xhtml">$it</a></li>""" }}</ol></nav></body></html>""",
            ) + names.associate { name -> "EPUB/$name.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>$name</title></head><body><h1>$name</h1>${(1..40).joinToString("") { "<p>Paragraph $it of chapter $name, long enough to fill the page with several lines of quiet words.</p>" }}</body></html>""" })
                .forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
    }
}
