package com.allient.folio

import android.graphics.RectF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Check spelling, with the real handwriting model and the device's own spell checker. */
class InkSpellingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val handwriting = context.getSharedPreferences("handwriting", 0)
    private val saved = handwriting.all.toMap()

    @Before fun english() { handwriting.edit().clear().commit(); HandwritingRecognizer.setLanguage(context, "en-US") }
    @After fun restore() {
        handwriting.edit().clear().apply { saved.forEach { (key, value) -> when (value) { is String -> putString(key, value); is Boolean -> putBoolean(key, value); is Int -> putInt(key, value); is Float -> putFloat(key, value); is Long -> putLong(key, value); is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet()) } } }.commit()
    }

    private fun check(page: NotebookPage, only: Set<String>? = null, ignored: Set<String> = emptySet()) = runBlocking {
        if (!HandwritingRecognizer.isDownloaded("en-US")) HandwritingRecognizer.download("en-US")
        InkSpelling.check(context, page, only, 1.6f, 96f, ignored)
    }
    private fun found(result: SpellingResult) = (result as? SpellingResult.Found)?.words ?: error("$result ${(result as? SpellingResult.NotChecked)?.why}")

    /** How much of it reaches the checker: the recognizer tends to put words right by itself. Printed for the docs. */
    @Test fun measuresWhatCanBeCaught() {
        val words = listOf("recieve", "seperate", "definately", "adress", "tommorow", "becuase", "freind", "wierd", "beleive", "occured", "untill", "goverment")
        var read = 0; var caught = 0
        for (word in words) {
            val ink = WrittenInk.write(word, 40f, 300f)
            val said = runBlocking { if (!HandwritingRecognizer.isDownloaded("en-US")) HandwritingRecognizer.download("en-US"); HandwritingRecognizer.recognize(ink, "en-US").firstOrNull() }
            val marks = check(NotebookPage(strokes = ink)).let { (it as? SpellingResult.Found)?.words.orEmpty() }
            val sentence = WrittenInk.write("the", 20f, 300f) + WrittenInk.write(word, 130f, 300f) + WrittenInk.write("is here", 390f, 300f)
            android.util.Log.i("InkSpellingTest", "in a line: " + (check(NotebookPage(strokes = sentence)).let { (it as? SpellingResult.Found)?.words?.map { w -> w.word to w.suggestions } ?: it }))
            if (said == word) read++
            if (marks.isNotEmpty()) caught++
            android.util.Log.i("InkSpellingTest", "$word read \"$said\" marked ${marks.map { it.word to it.suggestions }}")
        }
        android.util.Log.i("InkSpellingTest", "read as written $read, underlined $caught of ${words.size}")
        assertTrue("underlined $caught", caught > 0)
        // A right word the recognizer misreads may be marked, and Gboard doesn't always judge those alike: only words read right must be left alone.
        val right = listOf("receive", "house", "garden", "because", "friend", "yellow").map { word ->
            val ink = WrittenInk.write(word, 40f, 300f)
            Triple(word, runBlocking { HandwritingRecognizer.recognize(ink, "en-US").firstOrNull() }, found(check(NotebookPage(strokes = ink))).map { it.word })
        }
        android.util.Log.i("InkSpellingTest", "right words left alone: ${right.count { it.third.isEmpty() }} of 6: $right")
        val readRight = right.filter { it.first == it.second }
        assertTrue("$right", readRight.isNotEmpty() && readRight.all { it.third.isEmpty() })
    }

    @Test fun onlyTheWrongWordOfALineIsReplacedByInk() {
        val a = WrittenInk.write("the", 40f, 300f); val b = WrittenInk.write("goverment", 130f, 300f); val c = WrittenInk.write("is big", 440f, 300f)
        val page = NotebookPage(strokes = a + b + c)
        val word = found(check(page)).single { it.word == "goverment" } // "big" is read as "bis", which may be marked too
        assertEquals(b.map { it.id }.toSet(), word.strokes.map { it.id }.toSet())
        assertTrue("${word.suggestions}", "government" in word.suggestions)
        val (changed, letters, _) = InkSpelling.replace(context, page, word, "government", emptyList(), false, 1.6f)
        assertTrue(letters.isNotEmpty()); assertTrue(changed.texts.isEmpty())
        assertTrue("the others stay", changed.strokes.map { it.id }.containsAll((a + c).map { it.id }))
        val new = changed.strokes.filter { it.id in letters }
        assertTrue(new.all { it.color == b.first().color && it.layerId == b.first().layerId })
        assertEquals("in the same place", b.minOf { it.bounds.left }, new.minOf { it.bounds.left }, .03f)
        assertTrue("not over the next word", new.maxOf { it.bounds.right } <= c.minOf { it.bounds.left } + .01f)
        val height = { ink: List<InkStroke> -> ink.maxOf { it.bounds.bottom } - ink.minOf { it.bounds.top } }
        assertEquals("of the same size", height(b), height(new), height(b) * .4f)
        assertTrue("only the selection is checked", found(check(page, a.map { it.id }.toSet())).none { it.word != "the" })
        assertTrue("ignored", found(check(page, ignored = setOf(SpellingText.key("goverment")))).none { it.word == "goverment" })
    }

    @Test fun typedWordsAreCheckedAndReplacedInTheirText() {
        val text = InkText(text = "A fine day\nin the gardn becuase", x = .1f, y = .2f, size = 20f)
        val page = NotebookPage(texts = listOf(text))
        val words = found(check(page))
        assertEquals(listOf("gardn", "becuase"), words.map { it.word })
        assertTrue(words[0].box.right < words[1].box.left); assertTrue(words[0].box.top > .2f)
        val (changed, letters, rest) = InkSpelling.replace(context, page, words[0], "garden", words.drop(1), false, 1.6f)
        assertEquals("A fine day\nin the garden becuase", changed.texts.single().text); assertTrue(letters.isEmpty())
        assertTrue(rest.single().isOn(changed, emptyMap())); assertTrue(rest.single().box.left > words[1].box.left)
        assertEquals("A fine day\nin the garden because", InkSpelling.replace(context, changed, rest.single(), "because", emptyList(), false, 1.6f).first.texts.single().text)
    }

    @Test fun anUnknownLanguageIsSaidNotTakenForNoMistakes() = runBlocking {
        val answer = SpellChecker.check(context, listOf("saluton"), "eo")
        assertTrue("$answer", answer is SpellingAnswer.UnknownLanguage || answer is SpellingAnswer.NoChecker)
        assertEquals(SpellingResult.NothingWritten, check(NotebookPage()))
    }

    @Test fun aTapOnAMarkIsReportedAndWritingOverItStaysInk() = instrumentation.runOnMainSync {
        val canvas = InkCanvasView(context) {}
        canvas.layout(0, 0, 1200, 1920); canvas.threshold = .1f
        canvas.layers = listOf(InkLayer("ink", "Layer 1")); canvas.activeLayerId = "ink"
        val tapped = mutableListOf<String>()
        canvas.spelling.marks = listOf(SpellingMark("w", RectF(.2f, .2f, .5f, .25f))); canvas.spelling.onTap = { tapped += it }
        var tool = MotionEvent.TOOL_TYPE_STYLUS
        fun send(action: Int, x: Float, y: Float) {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, action, 1, arrayOf(MotionEvent.PointerProperties().apply { toolType = tool }),
                arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = 1f }), 0, 0, 1f, 1f, 0, 0, if (tool == MotionEvent.TOOL_TYPE_FINGER) InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_STYLUS, 0)
            canvas.onTouchEvent(event); event.recycle()
        }
        // A dot of the pen is writing, as on an i. The finger, or the pen with a tool that doesn't write, opens the word.
        send(MotionEvent.ACTION_DOWN, 400f, 430f); send(MotionEvent.ACTION_UP, 401f, 431f)
        assertTrue("$tapped", tapped.isEmpty()); assertEquals("the dot stays", 1, canvas.strokes.size)
        canvas.mode = CanvasMode.Lasso; send(MotionEvent.ACTION_DOWN, 400f, 430f); send(MotionEvent.ACTION_UP, 401f, 431f); canvas.mode = CanvasMode.Write
        assertEquals(listOf("w"), tapped); tapped.clear(); canvas.strokes = emptyList()
        tool = MotionEvent.TOOL_TYPE_FINGER
        SystemClock.sleep(800) // a finger right after the pen is a palm
        send(MotionEvent.ACTION_DOWN, 400f, 430f); send(MotionEvent.ACTION_UP, 401f, 431f)
        assertEquals(listOf("w"), tapped); assertTrue(canvas.strokes.isEmpty())
        tool = MotionEvent.TOOL_TYPE_STYLUS
        send(MotionEvent.ACTION_DOWN, 300f, 430f); for (i in 1..8) send(MotionEvent.ACTION_MOVE, 300f + i * 40f, 430f); send(MotionEvent.ACTION_UP, 640f, 430f)
        assertEquals(1, tapped.size); assertEquals(1, canvas.strokes.size)
        assertEquals("from where it began", .25f, canvas.strokes.single().points.first().x, .01f)
        assertNotNull(canvas.onScreen(RectF(.2f, .2f, .5f, .25f)))
    }

    @Test fun aWordPartlyOnALockedOrHiddenLayerIsLeftAlone() = instrumentation.runOnMainSync {
        val word = WrittenInk.write("goverment", 130f, 300f)
        for (closed in listOf(InkLayer("b", "B", locked = true), InkLayer("b", "B", visible = false), InkLayer("b", "B"))) {
            val ink = word.mapIndexed { i, stroke -> stroke.copy(layerId = if (i == word.lastIndex) "b" else "a") }
            var page = NotebookPage(strokes = ink, layers = listOf(InkLayer("a", "A"), closed)); val said = mutableListOf<String>(); var changes = 0
            val assist = NoteAssist(context, context.resources, kotlinx.coroutines.MainScope(), NotebookFiles(context), WebPanelState(context.getSharedPreferences("web-test", 0)))
            assist.host = NoteHost(note = { Notebook(title = "n", pages = listOf(page)) }, page = { page }, canvas = { null }, editable = { id -> page.layers.any { it.id == id && it.visible && !it.locked } },
                layer = { "a" }, apply = { page = it; changes++ }, importPicture = {}, say = { said += it }, busy = {}, written = {})
            val box = RectF(ink.minOf { it.bounds.left }, ink.minOf { it.bounds.top }, ink.maxOf { it.bounds.right }, ink.maxOf { it.bounds.bottom })
            assist.replace(FoundWord("goverment", listOf("government"), box, ink), "government")
            val open = closed.visible && !closed.locked
            assertEquals("$closed", if (open) 1 else 0, changes); assertEquals("$closed", if (open) 0 else 1, said.size)
            assertEquals("$closed", !open, page.strokes == ink)
        }
    }
}
