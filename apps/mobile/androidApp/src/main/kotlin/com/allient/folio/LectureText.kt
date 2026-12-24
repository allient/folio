package com.allient.folio

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/** What turns a recording into text; the app's is [DeviceSpeech], tests have their own. */
internal interface SpeechReader {
    sealed interface Event {
        /** The speech model is on its way; [part] is 0..1, or null while its size is not known. */
        data class Downloading(val part: Float?) : Event
        /** Words that are settled; what follows is written after them. */
        data class Said(val text: String) : Event
        /** Words still being heard, replaced by the next event. */
        data class Hearing(val text: String) : Event
    }
    class Unavailable : Exception("No speech model for this device or language")
    suspend fun read(file: File, language: String, onEvent: (Event) -> Unit)
}

/** ML Kit's speech model, on the device: the recording is never sent anywhere. It needs Android 12 and works only while Folio is on screen. */
@RequiresApi(31)
internal object DeviceSpeech : SpeechReader {
    override suspend fun read(file: File, language: String, onEvent: (SpeechReader.Event) -> Unit) {
        val client = SpeechRecognition.getClient(speechRecognizerOptions {
            locale = Locale.forLanguageTag(language); preferredMode = SpeechRecognizerOptions.Mode.MODE_BASIC
        })
        try {
            if (client.checkStatus() == FeatureStatus.UNAVAILABLE) throw SpeechReader.Unavailable()
            if (client.checkStatus() != FeatureStatus.AVAILABLE) {
                var size = 0L
                client.download().collect { status ->
                    when (status) {
                        is DownloadStatus.DownloadStarted -> { size = status.bytesToDownload; onEvent(SpeechReader.Event.Downloading(null)) }
                        is DownloadStatus.DownloadProgress -> onEvent(SpeechReader.Event.Downloading(if (size > 0) (status.totalBytesDownloaded.toFloat() / size).coerceIn(0f, 1f) else null))
                        is DownloadStatus.DownloadFailed -> throw status.e
                        else -> Unit
                    }
                }
            }
            AudioSource.fromFile(file).use { source ->
                client.startRecognition(speechRecognizerRequest { audioSource = source }).flowOn(Dispatchers.IO).collect { heard ->
                    when (heard) {
                        is SpeechRecognizerResponse.PartialTextResponse -> onEvent(SpeechReader.Event.Hearing(heard.text))
                        is SpeechRecognizerResponse.FinalTextResponse -> onEvent(SpeechReader.Event.Said(heard.text))
                        is SpeechRecognizerResponse.ErrorResponse -> throw heard.e
                        else -> Unit
                    }
                }
            }
        } catch (error: GenAiException) {
            android.util.Log.w("LectureText", "Speech model error ${error.errorCode}")
            throw if (error.errorCode in CANNOT) SpeechReader.Unavailable() else error
        } catch (error: CancellationException) { throw error
        } catch (error: Exception) {
            // The speech service's own refusal comes as it is, in a class without a public name (an emulator gets one).
            android.util.Log.w("LectureText", "Speech service: ${error.message}")
            throw if (REFUSED.any { error.message.orEmpty().startsWith(it) }) SpeechReader.Unavailable() else error
        } finally { client.close() }
    }

    private val REFUSED = listOf("PERMISSION_DENIED", "UNIMPLEMENTED")
    /** What trying again does not help with: the device has no speech service, or none for this language. */
    private val CANNOT = setOf(
        GenAiException.ErrorCode.NOT_AVAILABLE, GenAiException.ErrorCode.NOT_SUPPORTED, GenAiException.ErrorCode.FEATURE_NOT_FOUND,
        GenAiException.ErrorCode.AICORE_INCOMPATIBLE, GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE,
    )
}

/**
 * Writes one recording out at a time. It lives with the open library, so closing the panel does not stop it. What was
 * heard before a failure is kept: [onDone] gets it with [stoppedEarly] set.
 */
internal class LectureText(
    private val context: Context, private val scope: CoroutineScope,
    private val reader: SpeechReader? = if (Build.VERSION.SDK_INT >= 31) DeviceSpeech else null,
    private val onDone: (recording: String, text: String) -> Unit,
) {
    enum class Problem { Unavailable, Stopped, Silent }

    private val preferences = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
    private var job: Job? = null
    /** The attachment being written out, or that [problem] is about. */
    var recording by mutableStateOf<String?>(null); private set
    var working by mutableStateOf(false); private set
    var text by mutableStateOf(""); private set
    var hearing by mutableStateOf(""); private set
    /** The model's download, 0..1; negative while there is none. */
    var download by mutableFloatStateOf(-1f); private set
    var problem by mutableStateOf<Problem?>(null); private set

    val supported get() = reader != null
    var language by mutableStateOf(preferences.getString("lectureLanguage", null)?.takeIf { it in languages } ?: languageFor(Locale.getDefault())); private set
    fun choose(tag: String) { language = tag; preferences.edit().putString("lectureLanguage", tag).apply() }

    fun start(attachment: NoteAttachment) {
        if (working || reader == null) return
        recording = attachment.id; working = true; text = ""; hearing = ""; download = -1f; problem = null
        AppAnalytics.event("lecture_to_text", "language" to language)
        job = scope.launch {
            var failed: Problem? = null
            try {
                reader.read(File(attachment.path), language) { event ->
                    scope.launch(Dispatchers.Main.immediate) {
                        when (event) {
                            is SpeechReader.Event.Downloading -> download = event.part ?: 0f
                            is SpeechReader.Event.Hearing -> { download = -1f; hearing = event.text }
                            is SpeechReader.Event.Said -> { download = -1f; hearing = ""; text = joined(text, event.text) }
                        }
                    }
                }
            } catch (cancelled: CancellationException) { working = false; throw cancelled }
            catch (_: SpeechReader.Unavailable) { failed = Problem.Unavailable }
            catch (error: Exception) { AppAnalytics.recordFailure(error, "lecture-text"); failed = Problem.Stopped }
            kotlinx.coroutines.yield()
            working = false; hearing = ""; download = -1f
            problem = failed ?: if (text.isBlank()) Problem.Silent else null
            if (text.isNotBlank()) onDone(attachment.id, text)
        }
    }

    fun stop() { job?.cancel(); working = false; recording = null; problem = null; text = ""; hearing = "" }

    companion object {
        /** What the model hears well (the first) or in its trial languages. */
        val languages = listOf("en-US", "es-ES", "pt-BR", "fr-FR", "de-DE", "hi-IN", "cmn-Hans-CN", "cmn-Hant-TW", "it-IT", "ja-JP", "ko-KR", "pl-PL", "ru-RU", "tr-TR", "vi-VN")

        fun languageFor(locale: Locale): String = when {
            locale.language == "zh" -> if (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) "cmn-Hant-TW" else "cmn-Hans-CN"
            else -> languages.firstOrNull { it.substringBefore('-') == locale.language } ?: "en-US"
        }

        /** Each settled piece starts a new line; the model settles one where the speaker pauses. */
        fun joined(text: String, piece: String): String = piece.trim().let { if (it.isEmpty()) text else if (text.isEmpty()) it else "$text\n$it" }

        fun name(tag: String): String = Locale.forLanguageTag(tag.replace("cmn-", "zh-")).let { locale ->
            (if (locale.language == "zh") locale.getDisplayName(locale) else locale.getDisplayLanguage(locale)).replaceFirstChar { it.titlecase(locale) }
        }
    }
}

/** The text of a recording: write it out, read it, copy it or put it on pages of its own. */
@Composable
internal fun LectureTextDialog(attachment: NoteAttachment, lecture: LectureText, onAddPages: (() -> Unit)?, onDismiss: () -> Unit) {
    val context = LocalContext.current; val english = rememberEnglishResources()
    val mine = lecture.recording == attachment.id
    val working = lecture.working && mine
    val written = if (working) lecture.text else attachment.transcript
    ToolDialog(stringResource(R.string.lecture_title), onDismiss, tag = english.getString(R.string.lecture_title)) {
        Text(attachment.name.removeSuffix(".m4a"), fontSize = 13.sp, color = ChromeMuted)
        if (!lecture.supported) Text(stringResource(R.string.lecture_needs_android), Modifier.testTag("lecture-unsupported"), fontSize = 14.sp)
        else {
            if (mine && !working) lecture.problem?.let { problem ->
                Text(stringResource(when {
                    problem == LectureText.Problem.Unavailable -> R.string.lecture_unavailable
                    problem == LectureText.Problem.Silent -> R.string.lecture_silent
                    lecture.text.isNotBlank() -> R.string.lecture_stopped_early
                    else -> R.string.lecture_failed
                }), Modifier.testTag("lecture-problem"), fontSize = 14.sp, color = FolioColors.Danger)
            }
            if (written.isNotBlank() || (working && lecture.hearing.isNotBlank())) SelectionContainer(Modifier.fillMaxWidth()) {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).testTag("lecture-text")) {
                    if (written.isNotBlank()) Text(written, fontSize = 15.sp, lineHeight = 22.sp, color = ChromeInk)
                    if (working && lecture.hearing.isNotBlank()) Text(lecture.hearing, fontSize = 15.sp, lineHeight = 22.sp, color = ChromeMuted)
                }
            } else if (!working) Text(stringResource(R.string.lecture_intro), fontSize = 14.sp, color = ChromeInk)
            if (working) {
                if (lecture.download >= 0f) {
                    Text(stringResource(R.string.lecture_downloading), fontSize = 13.sp, color = ChromeMuted)
                    LinearProgressIndicator(progress = { lecture.download }, modifier = Modifier.fillMaxWidth())
                } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.lecture_working), Modifier.weight(1f), fontSize = 13.sp, color = ChromeMuted)
                }
                TextButton(lecture::stop, Modifier.testTag("lecture-stop")) { Text(stringResource(R.string.reader_cancel)) }
            } else {
                if (written.isNotBlank()) {
                    onAddPages?.let { ToolAction(InkIcon.AddPage, stringResource(R.string.lecture_add_pages), more = false) { it() } }
                    ToolAction(InkIcon.Copy, stringResource(R.string.lecture_copy), more = false) {
                        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(attachment.name, written)); onDismiss()
                    }
                }
                // On a phone the language gets a line of its own: cut short, it no longer says which one is chosen.
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    LanguageChoice(lecture.language, lecture::choose, Modifier)
                    if (written.isBlank()) Button({ lecture.start(attachment) }, Modifier.heightIn(min = 48.dp).testTag("lecture-start"), enabled = !lecture.working) { Text(stringResource(R.string.lecture_start)) }
                    else TextButton({ lecture.start(attachment) }, Modifier.testTag("lecture-start"), enabled = !lecture.working) { Text(stringResource(R.string.lecture_again)) }
                }
            }
        }
    }
}

@Composable
private fun LanguageChoice(language: String, onChoose: (String) -> Unit, modifier: Modifier) = Box(modifier) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }, Modifier.testTag("lecture-language")) { Text(stringResource(R.string.lecture_language, LectureText.name(language))) }
    DropdownMenu(open, { open = false }) {
        LectureText.languages.forEach { tag -> DropdownMenuItem({ Text(LectureText.name(tag), fontWeight = if (tag == language) FontWeight.SemiBold else FontWeight.Normal) }, { open = false; onChoose(tag) }) }
    }
}

/** The panel for recording [id] of [notebook]; [onPages] gets the pages made of its text. An infinite canvas has no pages to add. */
@Composable
internal fun LecturePanel(id: String?, notebook: Notebook, lecture: LectureText, files: NotebookFiles, paper: String, onDismiss: () -> Unit, onPages: (List<NotebookPage>) -> Unit) {
    val attachment = notebook.attachments.firstOrNull { it.id == id } ?: return
    val scope = rememberCoroutineScope()
    LectureTextDialog(attachment, lecture, onAddPages = if (notebook.infiniteCanvas) null else ({
        scope.launch {
            val pages = kotlinx.coroutines.withContext(Dispatchers.Default) { files.transcriptPages(attachment.name.removeSuffix(".m4a"), attachment.transcript, notebook.pageAspect)
                .map { page -> page.copy(paperColor = paper, texts = page.texts.map { it.copy(color = PagePaper.inkOn(paper, it.color)) }) } }
            onDismiss()
            if (pages.isNotEmpty()) onPages(pages)
        }
    }), onDismiss)
}
