package com.allient.folio

import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Issue #16 end to end, with the real ML Kit models on the device and handwriting-like ink ([WrittenInk]): Hindi and
 * English mixed by a second language, Hindi signs kept with their word, and a sign added once the word is text.
 */
@RunWith(AndroidJUnit4::class)
class MixedHandwritingTest {
    companion object {
        @BeforeClass @JvmStatic fun models() = runBlocking {
            // Downloads each model once; later runs find it on the device.
            for (tag in listOf("hi", "en-US", "es")) HandwritingRecognizer.recognize(WrittenInk.write("a", 60f, 200f), tag)
        }
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Reads [ink] as Live Beautify does, counting the recognizer calls. */
    private fun read(ink: List<InkStroke>, first: String, second: String, calls: MutableList<String> = mutableListOf()) = runBlocking {
        readLine(ink, first, second) { strokes, tag -> calls += tag; HandwritingRecognizer.recognize(strokes, tag).firstOrNull() }
    }

    private fun right(ink: List<InkStroke>) = ink.maxOf { s -> s.points.maxOf { it.x } } * 600f

    private val hindiWords = listOf("नमस्ते", "किताब", "मेरे", "भारत", "हिंदी", "पानी", "कैसे", "मैं", "कि", "की", "से", "है")

    @Test fun everyHindiWordIsOneLine() {
        for (word in hindiWords) assertEquals(word, 1, HandwritingLayout.lines(WrittenInk.write(word, 60f, 200f)).size)
    }

    @Test fun linesWrittenOneUnderAnotherStayApart() {
        val ink = WrittenInk.write("hello", 60f, 200f) + WrittenInk.write("नमस्ते", 60f, 280f) + WrittenInk.write("मेरे", 60f, 360f)
        assertEquals(3, HandwritingLayout.lines(ink).size)
    }

    // Issue #16: a word written on the next line before the pause ends is read with the other fresh ink, and must stay a line of its own
    // when the lines are close (the headline of the second line may touch what hangs from the first).
    @Test fun lineWrittenCloseUnderAnotherStaysApart() {
        val first = WrittenInk.write("नमस्ते", 60f, 200f)
        val bottom = first.maxOf { s -> s.points.maxOf { it.y } } * 960f
        for (word in listOf("किताब", "से", "मेरे")) for (gap in listOf(8f, 6f, 4f)) {
            val below = WrittenInk.write(word, 70f, bottom + gap)
            assertEquals("$word at $gap", 2, HandwritingLayout.lines(first + below).size)
        }
    }

    @Test fun englishWithHindiFirstIsReadInEnglish() {
        for (word in listOf("school", "notes", "hello")) {
            val alone = read(WrittenInk.write(word, 60f, 200f), "hi", "")
            assertEquals(word, read(WrittenInk.write(word, 60f, 200f), "hi", "en-US"))
            println("$word: Hindi alone read \"$alone\"")
        }
    }

    @Test fun hindiWithHindiFirstIsReadOnceInDevanagari() {
        for (word in hindiWords.take(6)) {
            val calls = mutableListOf<String>()
            val text = read(WrittenInk.write(word, 60f, 200f), "hi", "en-US", calls)
            assertEquals(word, "Deva", textScript(assertNotNullText(text)))
            assertEquals(word, listOf("hi"), calls)
        }
    }

    @Test fun hindiWithEnglishFirstIsReadInDevanagari() {
        for (word in hindiWords.take(6)) assertEquals(word, "Deva", textScript(assertNotNullText(read(WrittenInk.write(word, 60f, 200f), "en-US", "hi"))))
    }

    @Test fun englishWithEnglishFirstStaysEnglish() {
        for (word in listOf("school", "notes", "hello")) assertEquals(word, read(WrittenInk.write(word, 60f, 200f), "en-US", "hi"))
    }

    @Test fun withoutASecondLanguageNothingChanges() {
        val ink = WrittenInk.write("school", 60f, 200f)
        val calls = mutableListOf<String>()
        assertEquals(runBlocking { HandwritingRecognizer.recognize(ink, "hi").firstOrNull() }, read(ink, "hi", "", calls))
        assertEquals(listOf("hi"), calls)
    }

    @Test fun twoLanguagesOfOneScriptReadOnlyTheFirst() {
        val calls = mutableListOf<String>()
        assertNotNull(read(WrittenInk.write("hola", 60f, 200f), "es", "en-US", calls))
        assertEquals(listOf("es"), calls)
    }

    @Test fun aLineMixingEnglishAndHindiKeepsBothWords() {
        val english = WrittenInk.write("hello", 60f, 200f)
        val line = english + WrittenInk.write("नमस्ते", right(english) + 30f, 200f)
        assertEquals(1, HandwritingLayout.lines(line).size)
        assertEquals(2, HandwritingLayout.words(line).size)
        for ((first, second) in listOf("hi" to "en-US", "en-US" to "hi")) {
            val text = assertNotNullText(read(line, first, second))
            assertTrue("$first: $text", text.startsWith("hello "))
            assertEquals("$first: $text", "Deva", textScript(text.substringAfter(' ')))
        }
    }

    @Test fun aLineMixingHindiAndEnglishKeepsBothWords() {
        val hindi = WrittenInk.write("किताब", 60f, 200f)
        val line = hindi + WrittenInk.write("notes", right(hindi) + 30f, 200f)
        val text = assertNotNullText(read(line, "hi", "en-US"))
        assertEquals(text, "Deva", textScript(text.substringBefore(' ')))
        assertTrue(text, text.endsWith(" notes"))
    }

    @Test fun lettersOfOneWordAreOneWord() {
        for (word in listOf("school", "hello", "notes") + hindiWords) assertEquals(word, 1, HandwritingLayout.words(WrittenInk.write(word, 60f, 200f)).size)
    }

    // A sign written after Beautify turned its word into text: the word's own ink and the sign are read again together,
    // and the new text takes the old one's place. The next word, written beside it, is a word of its own.

    private class Replaced(val strokes: List<InkStroke>, val text: String, val replacing: List<String>, val made: List<String>)

    private fun beautify(steps: List<(NotebookPage) -> NotebookPage>, first: String = "hi", second: String = "en-US"): List<Replaced> {
        val prefs = context.getSharedPreferences("handwriting", android.content.Context.MODE_PRIVATE)
        val before = prefs.all.toMap()
        HandwritingRecognizer.setLanguage(context, first); HandwritingRecognizer.setSecondLanguage(context, second)
        val calls = mutableListOf<Replaced>()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val page = mutableStateOf(NotebookPage())
                val handled = mutableSetOf<String>()
                scenario.onActivity { activity ->
                    activity.setContent {
                        LiveBeautify(page.value, handled, editable = { true }, writing = { false }) { strokes, text, replacing ->
                            val box = InkText(text = text)
                            val ids = strokes.map { it.id }.toSet()
                            page.value = page.value.copy(strokes = page.value.strokes.filterNot { it.id in ids || it.id in replacing },
                                texts = page.value.texts.filterNot { it.id in replacing } + box)
                            listOf(box.id).also { calls += Replaced(strokes, text, replacing, it) }
                        }
                    }
                }
                steps.forEachIndexed { index, step ->
                    scenario.onActivity { page.value = step(page.value) }
                    val deadline = System.currentTimeMillis() + 20_000
                    while (calls.size <= index && System.currentTimeMillis() < deadline) Thread.sleep(100)
                    assertEquals("step $index was read", index + 1, calls.size)
                }
                scenario.onActivity { assertTrue("no ink left", page.value.strokes.isEmpty()) }
            }
        } finally {
            prefs.edit().clear().apply { before.forEach { (key, value) -> putString(key, value as String) } }.commit()
        }
        return calls
    }

    @Test fun aSignWrittenAfterItsWordBecameTextIsReadWithIt() {
        val ink = WrittenInk.write("मेरे", 60f, 200f)
        // The headline is the top of the tallest stroke; the signs are what lies above it.
        val headline = ink.maxBy { s -> s.points.maxOf { it.y } - s.points.minOf { it.y } }.points.minOf { it.y }
        val (signs, word) = ink.partition { s -> s.points.maxOf { it.y } <= headline + 2f / 960f }
        assertTrue("the word has signs above it", signs.isNotEmpty())
        val calls = beautify(listOf({ it.copy(strokes = word) }, { it.copy(strokes = it.strokes + signs) }))
        assertEquals(emptyList<String>(), calls[0].replacing)
        assertEquals(calls[0].made, calls[1].replacing)
        assertEquals((word + signs).map { it.id }, calls[1].strokes.map { it.id })
        assertEquals("Deva", textScript(calls[1].text))
    }

    @Test fun theNextWordWrittenBesideIsReadOnItsOwn() {
        val first = WrittenInk.write("नमस्ते", 60f, 200f)
        val next = WrittenInk.write("hello", right(first) + 30f, 200f)
        val calls = beautify(listOf({ it.copy(strokes = first) }, { it.copy(strokes = it.strokes + next) }))
        assertEquals(emptyList<String>(), calls[1].replacing)
        assertEquals(next.map { it.id }, calls[1].strokes.map { it.id })
        assertEquals("hello", calls[1].text)
    }

    @Test fun aWordWrittenOnTheNextLineIsReadOnItsOwn() {
        val first = WrittenInk.write("नमस्ते", 60f, 200f)
        val below = WrittenInk.write("से", 60f, 270f)
        val calls = beautify(listOf({ it.copy(strokes = first) }, { it.copy(strokes = it.strokes + below) }))
        assertEquals(emptyList<String>(), calls[1].replacing)
        assertEquals(below.map { it.id }, calls[1].strokes.map { it.id })
    }

    // Issue #16: lines written close together. A word on the next line is a word of its own, not a sign of the word above.
    @Test fun aWordWrittenCloseUnderTheLineAboveIsReadOnItsOwn() {
        val first = WrittenInk.write("नमस्ते", 60f, 200f)
        val bottom = first.maxOf { s -> s.points.maxOf { it.y } } * 960f
        val below = WrittenInk.write("किताब", 70f, bottom + 2f)
        val calls = beautify(listOf({ it.copy(strokes = first) }, { it.copy(strokes = it.strokes + below) }))
        assertEquals(emptyList<String>(), calls[1].replacing)
        assertEquals(below.map { it.id }, calls[1].strokes.map { it.id })
    }

    // A heading and a smaller word touching it, or a word written zoomed out and one written later over it at 200 %: the
    // small word was taken for a sign of the big one, and its ink was gone.
    @Test fun aSmallWordTouchingABigOneIsReadOnItsOwn() {
        val heading = WrittenInk.write("Hello", 60f, 200f, size = 90f)
        val bottom = heading.maxOf { s -> s.points.maxOf { it.y } } * 960f
        val spots = mapOf("under" to (70f to bottom - 10f), "over" to (90f to bottom - 50f))
        for ((where, spot) in spots) for (languages in listOf("en-US" to "", "hi" to "en-US")) {
            val small = WrittenInk.write("notes", spot.first, spot.second, size = 45f)
            assertTrue(where, HandwritingLayout.belongsTo(small, heading))
            val calls = beautify(listOf({ it.copy(strokes = heading) }, { it.copy(strokes = it.strokes + small) }), languages.first, languages.second)
            assertEquals(where, emptyList<String>(), calls[1].replacing)
            assertEquals(where, small.map { it.id }, calls[1].strokes.map { it.id })
            // With Hindi first, the model itself may misread so small a word.
            if (languages.second.isEmpty()) assertEquals(where, "notes", calls[1].text)
        }
    }

    private fun assertNotNullText(text: String?): String { assertNotNull(text); return text!! }
}
