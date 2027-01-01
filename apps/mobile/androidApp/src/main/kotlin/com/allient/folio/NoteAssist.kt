package com.allient.folio

import android.content.Context
import android.content.res.Resources
import android.graphics.RectF
import android.net.Uri
import android.webkit.WebSettings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.common.MlKitException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What the mini browser and the spelling check need from the open note. The functions are the editor's own, read when used. */
internal class NoteHost(
    val note: () -> Notebook,
    val page: () -> NotebookPage,
    val canvas: () -> InkCanvasView?,
    val editable: (layerId: String) -> Boolean,
    /** The layer new things go on, or null (after saying so) when it can't be changed. */
    val layer: () -> String?,
    /** One undo step. */
    val apply: (NotebookPage) -> Unit,
    val importPicture: (Uri) -> Unit,
    val say: (String) -> Unit,
    val busy: (String?) -> Unit,
    /** Letters written by Folio itself, which Beautify must not read again. */
    val written: (Set<String>) -> Unit,
)

/** Joins the note with the mini browser ([web], issue #36) and the spelling check of handwriting. */
@Stable
internal class NoteAssist(private val context: Context, private val resources: Resources, private val scope: CoroutineScope, private val files: NotebookFiles, val web: WebPanelState) {
    lateinit var host: NoteHost
    private var pageId = ""
    private var found by mutableStateOf<List<FoundWord>?>(null)
    /** The word whose suggestions are open. */
    var picked by mutableStateOf<FoundWord?>(null)
        private set
    /** Words the person said are right, while the note is open. */
    private val ignored = mutableSetOf<String>()
    private var work: Job? = null

    // --- Mini browser ---

    /** Reads [strokes] with the handwriting language and searches for what they say. */
    fun searchInk(strokes: List<InkStroke>) = reading {
        val first = HandwritingRecognizer.language(context); val second = HandwritingRecognizer.secondLanguage(context)
        val text = HandwritingLayout.lines(strokes).mapNotNull { line -> readLine(line, first, second) { ink, language -> HandwritingRecognizer.recognize(ink, language).firstOrNull() } }.joinToString(" ")
        if (text.isBlank()) host.say(resources.getString(R.string.web_nothing_read)) else web.search(text)
    }

    fun searchText(text: String) = web.search(text)

    /** Text chosen on a website becomes a text box in the middle of what is on the screen. A long one takes time to lay out. */
    fun addText(text: String, complete: Boolean) {
        val layer = host.layer() ?: return
        val canvas = host.canvas(); val page = host.page(); val infinite = host.note().infiniteCanvas && !InfinitePaper.fixedWidth(page.template)
        val shape = canvas?.pageShape ?: 1.6f; val (x, y) = canvas?.shownCenter()?.let { it.x to it.y } ?: (.5f to .5f)
        scope.launch {
            val (box, fits) = withContext(Dispatchers.Default) { webTextBox(text, page, layer, infinite, shape, x, y) }
            // Another page or a layer locked meanwhile: the text has no place any more.
            if (host.page().id != page.id || !host.editable(layer)) return@launch
            host.canvas()?.flushInput()
            host.page().let { now -> host.apply(now.copy(texts = now.texts + box)) }
            web.notice = if (fits && complete) R.string.web_text_added else R.string.web_text_cut
        }
    }

    fun addPicture(address: String) {
        if (host.layer() == null) return
        val agent = web.view?.settings?.userAgentString ?: WebSettings.getDefaultUserAgent(context)
        web.notice = R.string.web_picture_adding
        scope.launch {
            try {
                host.importPicture(withContext(Dispatchers.IO) { WebPictures.fetch(context, address, agent) })
                if (web.notice == R.string.web_picture_adding) web.notice = null
            } catch (error: CancellationException) { throw error }
            // Not reported: the message of a network error names the site.
            catch (error: Exception) { web.notice = (error.findUserMessage()?.messageRes) ?: R.string.web_picture_failed }
            catch (_: OutOfMemoryError) { web.notice = R.string.web_picture_too_big }
        }
    }

    /** The website asked for a file and the person chose "This page": the only way anything of a note reaches a website. */
    fun sendPage() {
        host.canvas()?.flushInput()
        val note = host.note(); val page = host.page()
        val request = web.fileRequest ?: return
        scope.launch {
            val picture = try { withContext(Dispatchers.IO) { WebPictures.ofPage(context, files, note, page) } }
                catch (error: CancellationException) { web.answerFile(null, request); throw error }
                catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            if (picture == null) web.notice = R.string.web_page_picture_failed
            web.answerFile(picture?.let { arrayOf(it) }, request)
        }
    }

    // --- Spelling ---

    /** The words still wrong on the open page; null when nothing was checked. */
    @Composable
    fun words(page: NotebookPage): List<FoundWord>? {
        val all = found
        return remember(page.id, page.strokes, page.texts, all) {
            if (page.id != pageId || all == null) null else page.strokes.associateBy { it.id }.let { ink -> all.filter { it.isOn(page, ink) } }
        }
    }

    /** What the canvas underlines, and what a search marked. */
    @Composable
    fun marks(page: NotebookPage): List<SpellingMark> {
        val words = words(page); val search = matches
        return remember(words, search, page) { words.orEmpty().map { SpellingMark(it.id, it.box) } + search?.takeIf { it.isOn(page) }?.marks.orEmpty() }
    }

    private class Matches(val page: NotebookPage, val marks: List<SpellingMark>) {
        /** Until the page is written on or changed. */
        fun isOn(now: NotebookPage) = now.id == page.id && now.strokes.size == page.strokes.size && now.texts == page.texts && now.blocks == page.blocks
    }
    private var matches by mutableStateOf<Matches?>(null)
    private var search: Job? = null

    /** Marks where [query] stands on [page], which a search opened (issue #60). Handwriting is read, so its marks come a moment later. */
    fun showMatches(page: NotebookPage, query: String) {
        search?.cancel()
        fun mark(boxes: List<RectF>) { matches = Matches(page, boxes.mapIndexed { index, box -> SpellingMark("$FOUND$index", box, found = true) }) }
        search = scope.launch {
            val typed = withContext(Dispatchers.Default) { SearchMarks.typed(page, query, host.canvas()?.pageShape ?: 1.6f) }
            mark(typed); show(page, typed)
            val language = HandwritingRecognizer.language(context)
            if (!HomePreferencesStore(context).read().searchHandwriting) return@launch
            try {
                if (!HandwritingRecognizer.isDownloaded(language)) return@launch
                val written = withContext(Dispatchers.Default) { SearchMarks.written(page, query) { HandwritingRecognizer.recognize(it, language).firstOrNull() } }
                if (written.isNotEmpty()) { mark(typed + written); if (typed.isEmpty()) show(page, written) }
            } catch (error: CancellationException) { throw error }
            // The page is open all the same.
            catch (error: Exception) { AppAnalytics.recordFailure(error, "search_marks") }
        }
    }

    /** Brings the first of [boxes] into view when the page is larger than the screen. */
    private suspend fun show(page: NotebookPage, boxes: List<RectF>) {
        val first = boxes.minByOrNull { it.top } ?: return
        // The page opens first.
        repeat(20) { if (host.page().id != page.id) delay(50) }
        host.canvas()?.takeIf { host.page().id == page.id }?.bringIntoView(first)
    }

    fun pick(id: String) { if (id.startsWith(FOUND)) { matches = null; return }; picked = found?.firstOrNull { it.id == id } }

    /** Reads and checks the page, or only its strokes in [only]. */
    fun checkSpelling(only: Set<String>? = null) {
        host.canvas()?.flushInput()
        val page = host.page()
        stopSpelling()
        reading(R.string.spelling_checking) {
            val canvas = host.canvas()
            val result = InkSpelling.check(context, page, only, canvas?.pageShape ?: 1.6f, canvas?.tallestLetter ?: tallestLetter(0f, 1f), ignored)
            if (host.page().id != page.id) return@reading
            when (result) {
                is SpellingResult.Found -> { pageId = page.id; found = result.words }
                SpellingResult.NothingWritten -> host.say(resources.getString(R.string.spelling_nothing))
                is SpellingResult.NotChecked -> host.say(when (result.why) {
                    SpellingAnswer.UnknownLanguage -> resources.getString(R.string.spelling_unknown_language, displayName(HandwritingRecognizer.language(context)))
                    SpellingAnswer.NoAnswer -> resources.getString(R.string.spelling_no_answer)
                    else -> resources.getString(R.string.spelling_no_checker)
                })
            }
        }
    }

    fun stopSpelling() { found = null; picked = null }
    fun pick(word: FoundWord?) { picked = word }

    fun ignore(word: FoundWord) {
        ignored += SpellingText.key(word.word)
        found = found?.filterNot { SpellingText.key(it.word) == SpellingText.key(word.word) }
        picked = null
    }

    fun replace(word: FoundWord, suggestion: String) {
        host.canvas()?.flushInput()
        picked = null
        val page = host.page()
        val ink = page.strokes.associateBy { it.id }
        if (!word.isOn(page, ink)) return
        // A word can be written over several layers: with one of them locked or hidden, it stays whole.
        if (!(word.typed?.let { listOf(it.layerId) } ?: word.strokes.mapNotNull { ink[it.id]?.layerId }.distinct()).all(host.editable)) { host.say(resources.getString(R.string.editor_error_choose_layer)); return }
        val others = found.orEmpty().filterNot { it === word }
        val (changed, letters, rest) = InkSpelling.replace(context, page, word, suggestion, others, host.note().infiniteCanvas && !InfinitePaper.fixedWidth(page.template), host.canvas()?.pageShape ?: 1.6f)
        host.written(letters)
        host.apply(changed)
        found = rest
    }

    /** Runs [task], which reads handwriting, with its language downloaded first and its failures said. */
    private fun reading(label: Int = R.string.tools_hw_reading, task: suspend () -> Unit) {
        work?.cancel()
        work = scope.launch {
            try {
                val languages = listOf(HandwritingRecognizer.language(context), HandwritingRecognizer.secondLanguage(context)).filter { it.isNotEmpty() }
                for (language in languages) if (!HandwritingRecognizer.isDownloaded(language)) {
                    // Offline, a download would wait for ever.
                    if (!online(context)) { host.say(resources.getString(R.string.editor_beautify_setup_offline)); return@launch }
                    host.busy(resources.getString(R.string.tools_hw_downloading, displayName(language)))
                    HandwritingRecognizer.download(language)
                }
                host.busy(resources.getString(label))
                task()
            } catch (error: CancellationException) { throw error }
            catch (error: MlKitException) { host.say(resources.getString(if (error.errorCode == MlKitException.UNAVAILABLE) R.string.tools_hw_download_failed else R.string.tools_hw_read_failed)) }
            catch (error: Exception) { AppAnalytics.recordFailure(error, "note_reading"); host.say(error.userMessage(resources, R.string.tools_hw_read_failed)) }
            finally { host.busy(null) }
        }
    }
}

@Composable
internal fun rememberNoteAssist(web: WebPanelState, files: NotebookFiles, host: NoteHost): NoteAssist {
    val context = LocalContext.current; val resources = LocalResources.current; val scope = rememberCoroutineScope()
    val assist = remember(web, files) { NoteAssist(context, resources, scope, files, web) }
    assist.host = host
    web.onText = assist::addText
    return assist
}

private const val FOUND = "found-"
private const val WEB_TEXT_SIZE = 18f
private const val SMALLEST_WEB_TEXT = 11f

/**
 * [text] of a website as a text box around the point ([centerX], [centerY]) of the page, and whether all of it fits. It is
 * written smaller when it is long; on a page, what passes the bottom at the smallest size is left out.
 */
internal fun webTextBox(text: String, page: NotebookPage, layer: String, infinite: Boolean, shape: Float, centerX: Float, centerY: Float): Pair<InkText, Boolean> {
    val clean = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    fun lineHeight(block: InkText) = android.graphics.Paint().apply { textSize = block.size * 2f; typeface = InkTextTypefaces.typeface(block) }.fontSpacing / (1200f * shape)
    fun box(size: Float) = HandwritingLayout.fit(InkText(text = clean, size = size, layerId = layer), .8f)
    var block = box(WEB_TEXT_SIZE)
    fun height() = lineHeight(block) * block.text.count { it == '\n' }.plus(1)
    while (!infinite && height() > .94f && block.size > SMALLEST_WEB_TEXT) block = box((block.size - 1f).coerceAtLeast(SMALLEST_WEB_TEXT))
    val room = if (infinite) Int.MAX_VALUE else (.94f / lineHeight(block)).toInt().coerceAtLeast(1)
    val lines = block.text.lines()
    if (lines.size > room) block = block.copy(text = lines.take(room).joinToString("\n"))
    val width = block.boxWidth; val tall = height()
    // The first baseline is a line under the top.
    val first = lineHeight(block) * .8f
    val x = (centerX - width / 2f).let { if (infinite) it else it.coerceIn(.03f, (.98f - width).coerceAtLeast(.03f)) }
    val top = (centerY - tall / 2f).let { if (infinite) it else it.coerceIn(.02f, (.98f - tall).coerceAtLeast(.02f)) }
    val placed = block.copy(x = x, y = top + first)
    return placed.copy(color = if (infinite) placed.color else page.inkAt(x, top, shape, placed.color)) to (lines.size <= room)
}

/** Over the page while its spelling is checked: how many words look wrong, the next one, and the way out; and the suggestions of the word that was tapped. */
@Composable
internal fun BoxScope.SpellingLayer(assist: NoteAssist, page: NotebookPage) {
    val words = assist.words(page) ?: return
    // Turning the page or starting something else ends the check.
    DisposableEffect(page.id) { onDispose { assist.stopSpelling() } }
    Surface(Modifier.align(Alignment.TopCenter).padding(12.dp).widthIn(max = 560.dp).testTag("spelling-bar"), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ChromeLine), shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (words.isEmpty()) stringResource(R.string.spelling_none) else pluralStringResource(R.plurals.spelling_found, words.size, words.size),
                Modifier.weight(1f, fill = false).padding(end = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 14.sp, color = ChromeInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
            var next by remember { mutableIntStateOf(0) }
            if (words.isNotEmpty()) TextButton({ assist.pick(words[next % words.size]); next = (next + 1) % words.size }, Modifier.heightIn(min = 48.dp).testTag("spelling-next")) { Text(stringResource(R.string.spelling_next), maxLines = 1) }
            TextButton({ assist.stopSpelling() }, Modifier.heightIn(min = 48.dp).testTag("spelling-done")) { Text(stringResource(R.string.editor_study_done), maxLines = 1) }
        }
    }
    val word = assist.picked ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val place = remember(word) { assist.host.canvas()?.onScreen(word.box) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        if (place != null) Box(Modifier.offset { IntOffset((place.left - origin.x).roundToInt().coerceAtLeast(0), (place.top - origin.y).roundToInt().coerceAtLeast(0)) }
            .size(with(density) { place.width().toDp().coerceAtLeast(1.dp) }, with(density) { place.height().toDp() + 8.dp })) {
            DropdownMenu(true, { assist.pick(null) }, Modifier.widthIn(min = 200.dp, max = 320.dp).semantics { testTagsAsResourceId = true }.testTag("spelling-menu")) {
                Text(word.word, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 13.sp, color = ChromeMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (word.suggestions.isEmpty()) Text(stringResource(R.string.spelling_no_suggestions), Modifier.padding(horizontal = 12.dp, vertical = 12.dp), fontSize = 14.sp, color = ChromeInk)
                word.suggestions.forEachIndexed { index, suggestion ->
                    DropdownMenuItem({ Text(suggestion, fontSize = 17.sp, fontWeight = FontWeight.Medium) }, { assist.replace(word, suggestion) }, Modifier.testTag("spelling-suggestion-$index"))
                }
                HorizontalDivider(color = ChromeLine)
                DropdownMenuItem({ Text(stringResource(R.string.spelling_ignore)) }, { assist.ignore(word) }, Modifier.testTag("spelling-ignore"))
                DropdownMenuItem({ Text(stringResource(R.string.web_search_web)) }, { assist.pick(null); assist.searchText(word.word) }, Modifier.testTag("spelling-search"))
            }
        }
    }
}
