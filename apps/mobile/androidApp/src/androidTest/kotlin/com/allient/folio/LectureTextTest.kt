package com.allient.folio

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Writing a recording out: what is kept when it ends well, ends early or hears nothing, and the pages made of it. */
@RunWith(AndroidJUnit4::class)
class LectureTextTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val scope = MainScope()
    private val recording = NoteAttachment(id = "lecture", name = "Biology.m4a", mimeType = "audio/mp4", path = "/none.m4a")
    private val done = mutableListOf<Pair<String, String>>()

    @After fun stop() = scope.cancel()

    private fun lecture(read: suspend ((SpeechReader.Event) -> Unit) -> Unit): LectureText {
        lateinit var lecture: LectureText
        instrumentation.runOnMainSync {
            lecture = LectureText(context, scope, object : SpeechReader {
                override suspend fun read(file: File, language: String, onEvent: (SpeechReader.Event) -> Unit) = read(onEvent)
            }) { id, text -> done += id to text }
        }
        return lecture
    }
    private fun main(block: () -> Unit) { instrumentation.runOnMainSync(block); instrumentation.waitForIdleSync() }

    @Test fun whatWasHeardIsKeptLineByLine() {
        val end = CompletableDeferred<Unit>()
        val lecture = lecture { tell ->
            tell(SpeechReader.Event.Downloading(.5f)); tell(SpeechReader.Event.Hearing("The ce")); tell(SpeechReader.Event.Said("The cell. "))
            tell(SpeechReader.Event.Hearing("It has")); end.await(); tell(SpeechReader.Event.Said(" It has a wall."))
        }
        main { lecture.start(recording) }
        main {
            assertTrue(lecture.working); assertEquals("The cell.", lecture.text); assertEquals("It has", lecture.hearing); assertTrue(done.isEmpty())
            // One recording at a time.
            lecture.start(recording.copy(id = "other")); assertEquals("lecture", lecture.recording)
        }
        main { end.complete(Unit) }
        main { assertFalse(lecture.working); assertNull(lecture.problem); assertEquals("", lecture.hearing) }
        assertEquals(listOf("lecture" to "The cell.\nIt has a wall."), done)
    }

    @Test fun aFailureKeepsWhatWasHeard() {
        val lecture = lecture { tell -> tell(SpeechReader.Event.Said("Half")); error("model gone") }
        main { lecture.start(recording) }
        main { assertEquals(LectureText.Problem.Stopped, lecture.problem) }
        assertEquals(listOf("lecture" to "Half"), done)
    }

    @Test fun silenceAndAMissingModelReplaceNothing() {
        val silent = lecture { }
        main { silent.start(recording) }
        main { assertEquals(LectureText.Problem.Silent, silent.problem) }
        val missing = lecture { throw SpeechReader.Unavailable() }
        main { missing.start(recording) }
        main { assertEquals(LectureText.Problem.Unavailable, missing.problem) }
        assertTrue(done.isEmpty())
    }

    @Test fun cancellingSavesNothing() {
        val lecture = lecture { tell -> tell(SpeechReader.Event.Said("Half")); CompletableDeferred<Unit>().await() }
        main { lecture.start(recording) }
        main { lecture.stop() }
        main { assertFalse(lecture.working); assertEquals("", lecture.text) }
        assertTrue(done.isEmpty())
    }

    @Test fun theLanguageFollowsTheDevice() {
        assertEquals("pt-BR", LectureText.languageFor(Locale.forLanguageTag("pt-PT")))
        assertEquals("cmn-Hant-TW", LectureText.languageFor(Locale.TAIWAN))
        assertEquals("cmn-Hans-CN", LectureText.languageFor(Locale.CHINA))
        assertEquals("en-US", LectureText.languageFor(Locale.forLanguageTag("sw-KE")))
    }

    @Test fun theTextIsSavedWithTheRecordingAndFillsPages() {
        val note = Notebook(title = "Lecture", pages = listOf(NotebookPage()), attachments = listOf(recording.copy(transcript = "One.\nTwo."), recording.copy(id = "plain")))
        val json = NotebookStorage.serializeNotebook(note)
        assertEquals("Written only when set", 2, json.split("transcript").size)
        val read = NotebookStorage.readNotebook({ json.reader() }, 1_000_000, 1_000_000) { }
        assertEquals("One.\nTwo.", read.attachments.first().transcript)

        val spoken = (1..400).joinToString("\n") { "Sentence number $it is about cells and their walls." }
        val portrait = NotebookFiles(context).transcriptPages("Biology", spoken)
        val wide = NotebookFiles(context).transcriptPages("Biology", spoken, .625f)
        assertTrue(portrait.size > 1); assertTrue(wide.size > portrait.size)
        assertEquals("Biology", portrait.first().outline)
        listOf(portrait, wide).forEach { pages ->
            val words = pages.joinToString(" ") { page -> page.texts.single().text.replace('\n', ' ') }.replace(Regex("\\s+"), " ")
            assertTrue(words.startsWith("Sentence number 1 is")); assertTrue(words.endsWith("Sentence number 400 is about cells and their walls."))
        }
    }
}
