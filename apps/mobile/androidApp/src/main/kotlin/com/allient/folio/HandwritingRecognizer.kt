package com.allient.folio

import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.languageid.LanguageIdentification
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontFamily
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Handwriting to text with ML Kit Digital Ink Recognition. It runs on the device and reads pen
 * strokes (points in order, with timing), which is far more accurate for handwriting than OCR on an
 * image. Each language is a model of about 20 MB, downloaded the first time it is used.
 */
internal object HandwritingRecognizer {
    private const val PREFS = "handwriting"
    private const val LANGUAGE = "language"
    private const val RECENT = "recent"
    private const val SECOND = "second-language"
    private const val GESTURE = "-x-gesture"

    /**
     * Languages ML Kit can read, as (BCP-47 tag, display name), sorted by name. Shape, emoji and gesture models are left
     * out: a gesture model carries a language's name but reads marks ("caret:above"), not words.
     */
    val languages: List<Pair<String, String>> by lazy {
        DigitalInkRecognitionModelIdentifier.allModelIdentifiers()
            .map { it.languageTag }
            .filterNot { it.startsWith("zxx") || it.endsWith(GESTURE) }
            .distinct()
            .map { tag -> tag to Locale.forLanguageTag(tag).let { locale -> locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) } } }
            .sortedBy { it.second.lowercase(Locale.ROOT) }
    }
    private val supported by lazy { languages.mapTo(HashSet()) { it.first } }

    /** The saved language, else the device language when ML Kit supports it, else English. */
    fun language(context: Context): String {
        // A gesture model picked while the list offered them becomes that language's text model.
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LANGUAGE, null)?.removeSuffix(GESTURE)?.takeIf { it in supported }?.let { return it }
        val device = Locale.getDefault()
        return listOf(device.toLanguageTag(), device.language).firstOrNull { tag -> DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag) != null } ?: "en-US"
    }

    /** Languages used most recently, newest first, always starting with the current one (issue #10: quick switching). */
    fun recentLanguages(context: Context): List<String> {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(RECENT, null).orEmpty()
            .split(',').map { it.removeSuffix(GESTURE) }.filter { it in supported }.distinct()
        return withRecentChoice(saved, language(context))
    }

    fun setLanguage(context: Context, tag: String) {
        val recent = withRecentChoice(recentLanguages(context), tag)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LANGUAGE, tag).putString(RECENT, recent.joinToString(",")).apply()
    }

    /** Beautify's second language, for writing that mixes two (issue #16); "" when there is none or it is the first one. */
    fun secondLanguage(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SECOND, null)?.takeIf { it in supported && it != language(context) }.orEmpty()

    fun setSecondLanguage(context: Context, tag: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(SECOND, tag).apply()
    }

    /**
     * The model to read [text] with instead of [current]'s, when the text is clearly in another language; null to keep
     * [current]. A few letters are too little to judge. Runs on the device.
     */
    suspend fun betterLanguage(text: String, current: String, recent: List<String>): String? {
        if (text.count(Char::isLetter) < 10 || text.trim().split(Regex("\\s+")).size < 3) return null
        val identifier = LanguageIdentification.getClient(LanguageIdentificationOptions.Builder().setConfidenceThreshold(.7f).build())
        val found = try { identifier.identifyLanguage(text).await() } finally { identifier.close() }
        fun base(tag: String) = Locale.forLanguageTag(tag).language
        // Locale normalises old codes ("iw"/"he"), so both sides compare alike.
        val wanted = base(found)
        if (found == "und" || wanted == base(current)) return null
        val matching = languages.map { it.first }.filter { base(it) == wanted }
        val device = Locale.getDefault()
        // The user's own choice of variant first, then the phone's region, then the plain or usual one.
        return recent.firstOrNull { it in matching }
            ?: listOf("$wanted-${device.country}", wanted, "en-US", "$wanted-${wanted.uppercase(Locale.ROOT)}").firstOrNull { it in matching }
            ?: matching.firstOrNull()
    }

    suspend fun isDownloaded(tag: String): Boolean = model(tag)?.let { RemoteModelManager.getInstance().isModelDownloaded(it).await() } ?: false

    /** Downloads the model that reads [tag], unless it is here already. */
    suspend fun download(tag: String): DigitalInkRecognitionModel {
        val model = model(tag) ?: throw UserInputException(R.string.error_handwriting_language, "Handwriting in this language isn't supported.")
        val manager = RemoteModelManager.getInstance()
        if (!manager.isModelDownloaded(model).await()) onceMore { manager.download(model, DownloadConditions.Builder().build()).await() }
        return model
    }

    /**
     * Text candidates for [strokes], best first. Strokes use the page's normalized coordinates; they
     * are scaled to document units so the recognizer sees the real proportions of the writing.
     */
    suspend fun recognize(strokes: List<InkStroke>, tag: String): List<String> {
        val model = download(tag)
        val ink = Ink.builder().apply {
            var clock = 0L // Strokes keep their own timing; consecutive strokes get increasing times.
            strokes.filter { it.points.isNotEmpty() }.forEach { stroke ->
                val builder = Ink.Stroke.builder()
                stroke.points.forEach { p -> builder.addPoint(Ink.Point.create(p.x * DOC_WIDTH, p.y * DOC_HEIGHT, clock + p.elapsedMillis)) }
                addStroke(builder.build())
                clock += (stroke.points.last().elapsedMillis) + 200L
            }
        }.build()
        val points = strokes.flatMap { it.points }
        val width = ((points.maxOf { it.x } - points.minOf { it.x }) * DOC_WIDTH).coerceAtLeast(1f)
        val height = ((points.maxOf { it.y } - points.minOf { it.y }) * DOC_HEIGHT).coerceAtLeast(1f)
        val recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
        try {
            val context = RecognitionContext.builder().setPreContext("").setWritingArea(WritingArea(width, height)).build()
            return recognizer.recognize(ink, context).await().candidates.map { it.text }.filter { it.isNotBlank() }.distinct()
        } finally {
            recognizer.close()
        }
    }

    /**
     * [recognize] one written line at a time, which the recognizer reads far better than a paragraph, keeping the line
     * breaks. Other readings are offered only for a single line.
     */
    suspend fun recognizeLines(strokes: List<InkStroke>, tag: String): List<String> {
        val lines = HandwritingLayout.lines(strokes)
        if (lines.size <= 1) return recognize(strokes, tag)
        val text = lines.mapNotNull { recognize(it, tag).firstOrNull() }.joinToString("\n")
        return listOfNotNull(text.takeIf { it.isNotBlank() })
    }

    private fun model(tag: String): DigitalInkRecognitionModel? =
        DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)?.let { DigitalInkRecognitionModel.builder(it).build() }

    private const val DOC_WIDTH = 600f
    private const val DOC_HEIGHT = 960f
}

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}

/**
 * The "Convert to text" sheet: recognizes [strokes], lets the user pick or correct the text, then
 * replaces the handwriting with a text box ([onReplace]) or adds the text next to it ([onAdd]). [paper] is the page's colour, for the sample.
 */
@Composable
internal fun ConvertToTextPanel(strokes: List<InkStroke>, paper: String, onReplace: (String, FontChoice, Boolean) -> Unit, onAdd: (String, FontChoice) -> Unit,
                                /** Replaces the writing with a code block of the text, when the host offers it. */
                                onCode: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    var font by remember { mutableStateOf(HandFont.saved(context)) }
    fun pick(choice: FontChoice) { font = choice; HandFont.save(context, choice) }
    val editor = remember { context.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE) }
    var asInk by remember { mutableStateOf(editor.getBoolean("convertInk", false)) }
    val resources = LocalResources.current
    var language by remember { mutableStateOf(HandwritingRecognizer.language(context)) }
    // Detection runs once per selection and never after the user picked a language here.
    var detected by remember(strokes) { mutableStateOf(false) }
    var picked by remember(strokes) { mutableStateOf(false) }
    var recent by remember { mutableStateOf(HandwritingRecognizer.recentLanguages(context)) }
    var choosing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    // The spinner shows while reading or downloading; it used to be inferred from a trailing "…" in English text.
    var busy by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var text by remember { mutableStateOf("") }
    suspend fun run() {
        candidates = emptyList()
        busy = true
        status = if (HandwritingRecognizer.isDownloaded(language)) resources.getString(R.string.tools_hw_reading)
            else resources.getString(R.string.tools_hw_downloading, displayName(language))
        try {
            candidates = HandwritingRecognizer.recognizeLines(strokes, language)
            text = candidates.firstOrNull().orEmpty()
            status = if (candidates.isEmpty()) resources.getString(R.string.tools_hw_no_text) else null
            AppAnalytics.event("handwriting_converted", "language" to language.substringBefore('-'))
            if (!picked && !detected) {
                // A failed guess must not lose the reading that already worked.
                val better = try { HandwritingRecognizer.betterLanguage(text, language, recent) }
                    catch (error: CancellationException) { throw error }
                    catch (error: Exception) { AppAnalytics.recordError(error, "language_detection"); null }
                if (better != null) { detected = true; language = better } // reads again with that model
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            status = if (error is MlKitException && error.errorCode == MlKitException.UNAVAILABLE) resources.getString(R.string.tools_hw_download_failed)
            else error.userMessage(resources, R.string.tools_hw_read_failed)
        } finally {
            busy = false
        }
    }
    // Restarted (and the older reading cancelled) whenever the language changes.
    LaunchedEffect(language, strokes) { if (strokes.isNotEmpty()) run() }

    fun choose(tag: String) {
        choosing = false
        picked = true
        detected = false
        if (tag == language) { HandwritingRecognizer.setLanguage(context, tag); return }
        HandwritingRecognizer.setLanguage(context, tag)
        recent = HandwritingRecognizer.recentLanguages(context)
        language = tag
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Starts with the last language chosen, then switches by itself if the text is clearly another one; one tap opens the list with the recent ones first and a search.
        SelectorRow(stringResource(R.string.tools_hw_language),
            if (detected) stringResource(R.string.tools_hw_detected, displayName(language)) else displayName(language), "hw-language") { choosing = true }
        if (strokes.isEmpty()) Text(stringResource(R.string.tools_hw_select_first), fontSize = 13.sp, color = ChromeMuted)
        status?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(message, fontSize = 13.sp, color = ChromeMuted)
            }
        }
        // Gboard's pen handwriting works in this field too, for corrections.
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tools_hw_text)) }, minLines = 2, enabled = candidates.isNotEmpty() || text.isNotEmpty())
        // Other readings sit under the text they would replace, as plain links so they never look like languages.
        val others = candidates.take(4).filter { it != text }
        if (others.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            others.forEach { candidate ->
                Text(candidate, Modifier.heightIn(min = 40.dp).clickable { text = candidate }.padding(horizontal = 8.dp, vertical = 10.dp),
                    fontSize = 14.sp, color = Sage, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        // Beautify: the converted text can take any font, handwritten ones included.
        FontSelector(font, ::pick, sample = text)
        // As in Beautify while writing: each letter a shape of ink, to select, move and erase on its own (issue #45).
        ToolToggle(stringResource(R.string.editor_beautify_ink), stringResource(R.string.tools_hw_ink_detail), asInk) { asInk = it; editor.edit().putBoolean("convertInk", it).apply() }
        // As it will look on the page: the colour of the writing, which the text takes, on the page's own paper (never the theme's, issue #35).
        if (text.isNotBlank()) ConvertedSample(text.trim(), font, strokes.firstOrNull()?.color ?: PagePaper.inkOn(paper, 0xFF232927.toInt()), paper)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { onReplace(text.trim(), font, asInk) }, enabled = text.isNotBlank(), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.tools_hw_replace), maxLines = 1) }
            OutlinedButton(onClick = { onAdd(text.trim(), font) }, enabled = text.isNotBlank(), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.tools_hw_add_as_text), maxLines = 1) }
        }
        if (onCode != null) TextButton(onClick = { onCode(text.trimEnd()) }, enabled = text.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp).testTag("convert-code")) {
            Text(stringResource(R.string.editor_convert_as_code), maxLines = 1)
        }
    }

    if (choosing) LanguagePickerDialog(language, recent, ::choose, { choosing = false })
}

/** [page] with [strokes] replaced by [box], or by its letters as ink ([asInk]), and the ids of those letters. */
internal fun replaceHandwriting(page: NotebookPage, strokes: List<InkStroke>, box: InkText, asInk: Boolean, shape: Float): Pair<NotebookPage, Set<String>> {
    val replaced = strokes.map { it.id }.toSet()
    val rest = page.strokes.filterNot { it.id in replaced }
    val letters = if (asInk && strokes.isNotEmpty()) HandwritingLayout.glyphs(box, strokes.first(), shape) else emptyList()
    // A face with no outlines (emoji) has no letters to cut: the text box keeps the words.
    if (letters.isEmpty()) return page.copy(strokes = rest, texts = page.texts + box) to emptySet()
    return page.copy(strokes = rest + letters) to letters.map { it.id }.toSet()
}

@Composable
internal fun ConvertedSample(text: String, font: FontChoice, ink: Int, paper: String) {
    val context = LocalContext.current
    Text(text, Modifier.fillMaxWidth().testTag("convert-sample").background(Color(PagePaper.under(ink, paper)), RoundedCornerShape(12.dp))
        .border(1.dp, ChromeLine, RoundedCornerShape(12.dp)).padding(12.dp),
        fontFamily = remember(font) { font.family(context) }, fontSize = 26.sp, color = Color(ink), maxLines = 4)
}

/** The full language list: search by native name, name in the app language or tag; recent languages first. */
@Composable
internal fun LanguagePickerDialog(selected: String, recent: List<String>, onChoose: (String) -> Unit, onDismiss: () -> Unit,
    noneLabel: String? = null, onNone: () -> Unit = {}, all: List<Pair<String, String>> = HandwritingRecognizer.languages,
    title: String = stringResource(R.string.tools_hw_language_title)) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(query) { all.filter { (tag, name) -> matchesSearch(query, name, localName(tag), tag) } }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("hw-language-search"), singleLine = true,
                    placeholder = { Text(stringResource(R.string.tools_hw_search_languages)) },
                    leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), ChromeMuted) })
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    if (query.isBlank()) {
                        // An optional choice of no language at all, for the second language.
                        if (noneLabel != null) item(key = "none") {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onNone).padding(vertical = 6.dp).testTag("hw-language-none"), verticalAlignment = Alignment.CenterVertically) {
                                Text(noneLabel, Modifier.weight(1f), fontSize = 15.sp, color = if (selected.isEmpty()) Sage else ChromeInk,
                                    fontWeight = if (selected.isEmpty()) FontWeight.SemiBold else FontWeight.Normal)
                                if (selected.isEmpty()) LucideGlyph(Lucide.Check, Modifier.size(20.dp), Sage)
                            }
                        }
                        item { LanguageHeader(stringResource(R.string.tools_hw_recent)) }
                        items(recent, key = { "recent-$it" }) { tag -> LanguageRow(tag, tag == selected) { onChoose(tag) } }
                        item { LanguageHeader(stringResource(R.string.tools_hw_all_languages)) }
                    }
                    items(matches, key = { it.first }) { (tag, _) -> LanguageRow(tag, tag == selected) { onChoose(tag) } }
                    if (matches.isEmpty()) item {
                        Text(stringResource(R.string.tools_hw_no_language_match, query.trim()), Modifier.padding(vertical = 16.dp), fontSize = 14.sp, color = ChromeMuted)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.tools_close)) } })
}

@Composable
private fun LanguageHeader(label: String) =
    Text(label, Modifier.padding(top = 12.dp, bottom = 4.dp), fontSize = 12.sp, color = ChromeMuted, fontWeight = FontWeight.Medium)

/** Native name, with the name in the app language below when it differs, so "German" finds and explains "Deutsch". */
@Composable
private fun LanguageRow(tag: String, selected: Boolean, onClick: () -> Unit) {
    val name = displayName(tag)
    val local = localName(tag)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 15.sp, color = if (selected) Sage else ChromeInk, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!local.equals(name, ignoreCase = true)) Text(local, fontSize = 12.sp, color = ChromeMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) LucideGlyph(Lucide.Check, Modifier.size(20.dp), Sage)
    }
}

private val Sage: Color get() = FolioColors.Sage

/** A labelled value that opens its list. No press or hover shading: with a pen it stayed on and looked like a selection. */
@Composable
internal fun SelectorRow(label: String, value: String, tag: String, valueFont: FontFamily? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, ChromeLine, RoundedCornerShape(12.dp))
        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = ChromeMuted)
        Text(value, Modifier.weight(1f).padding(horizontal = 12.dp), fontSize = 16.sp, color = ChromeInk, fontFamily = valueFont,
            textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("▾", fontSize = 14.sp, color = ChromeMuted)
    }
}

/** The language's name in the app language (the JVM default, set by AppLocales). */
private fun localName(tag: String): String =
    Locale.forLanguageTag(tag).let { it.getDisplayName(Locale.getDefault()) }.replaceFirstChar { it.titlecase(Locale.getDefault()) }

internal fun displayName(tag: String): String =
    HandwritingRecognizer.languages.firstOrNull { it.first == tag }?.second ?: Locale.forLanguageTag(tag).displayName
