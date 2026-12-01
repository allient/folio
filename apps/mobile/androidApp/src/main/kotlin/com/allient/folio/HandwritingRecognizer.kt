package com.allient.folio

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

    /** Languages ML Kit can read, as (BCP-47 tag, display name), sorted by name. Shapes and emoji models are left out. */
    val languages: List<Pair<String, String>> by lazy {
        DigitalInkRecognitionModelIdentifier.allModelIdentifiers()
            .map { it.languageTag }
            .filterNot { it.startsWith("zxx") }
            .distinct()
            .map { tag -> tag to Locale.forLanguageTag(tag).let { locale -> locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) } } }
            .sortedBy { it.second.lowercase(Locale.ROOT) }
    }
    private val supported by lazy { languages.mapTo(HashSet()) { it.first } }

    /** The saved language, else the device language when ML Kit supports it, else English. */
    fun language(context: Context): String {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LANGUAGE, null)?.let { return it }
        val device = Locale.getDefault()
        return listOf(device.toLanguageTag(), device.language).firstOrNull { tag -> DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag) != null } ?: "en-US"
    }

    /** Languages used most recently, newest first, always starting with the current one (issue #10: quick switching). */
    fun recentLanguages(context: Context): List<String> {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(RECENT, null).orEmpty()
            .split(',').filter { it in supported }
        return withRecentChoice(saved, language(context))
    }

    fun setLanguage(context: Context, tag: String) {
        val recent = withRecentChoice(recentLanguages(context), tag)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LANGUAGE, tag).putString(RECENT, recent.joinToString(",")).apply()
    }

    suspend fun isDownloaded(tag: String): Boolean = model(tag)?.let { RemoteModelManager.getInstance().isModelDownloaded(it).await() } ?: false

    /**
     * Text candidates for [strokes], best first. Strokes use the page's normalized coordinates; they
     * are scaled to document units so the recognizer sees the real proportions of the writing.
     */
    suspend fun recognize(strokes: List<InkStroke>, tag: String): List<String> {
        val model = model(tag) ?: throw UserInputException(R.string.error_handwriting_language, "Handwriting in this language isn't supported.")
        val manager = RemoteModelManager.getInstance()
        if (!manager.isModelDownloaded(model).await()) manager.download(model, DownloadConditions.Builder().build()).await()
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

    private fun model(tag: String): DigitalInkRecognitionModel? =
        DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)?.let { DigitalInkRecognitionModel.builder(it).build() }

    private const val DOC_WIDTH = 600f
    private const val DOC_HEIGHT = 960f
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}

/**
 * The "Convert to text" sheet: recognizes [strokes], lets the user pick or correct the text, then
 * replaces the handwriting with a text box ([onReplace]) or adds the text next to it ([onAdd]).
 */
@Composable
internal fun ConvertToTextPanel(strokes: List<InkStroke>, onReplace: (String) -> Unit, onAdd: (String) -> Unit, onCopy: (String) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var language by remember { mutableStateOf(HandwritingRecognizer.language(context)) }
    var recent by remember { mutableStateOf(HandwritingRecognizer.recentLanguages(context)) }
    var choosing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    // The spinner shows while reading or downloading; it used to be inferred from a trailing "…" in English text.
    var busy by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var text by remember { mutableStateOf("") }
    fun run() = scope.launch {
        candidates = emptyList()
        busy = true
        status = if (HandwritingRecognizer.isDownloaded(language)) resources.getString(R.string.tools_hw_reading)
            else resources.getString(R.string.tools_hw_downloading, displayName(language))
        try {
            candidates = HandwritingRecognizer.recognize(strokes, language)
            text = candidates.firstOrNull().orEmpty()
            status = if (candidates.isEmpty()) resources.getString(R.string.tools_hw_no_text) else null
            AppAnalytics.event("handwriting_converted", "language" to language.substringBefore('-'))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            status = if (error is MlKitException && error.errorCode == MlKitException.UNAVAILABLE) resources.getString(R.string.tools_hw_download_failed)
            else error.userMessage(resources, R.string.tools_hw_read_failed)
        } finally {
            busy = false
        }
    }
    LaunchedEffect(language, strokes) { if (strokes.isNotEmpty()) run() }

    fun choose(tag: String) {
        choosing = false
        if (tag == language) return
        HandwritingRecognizer.setLanguage(context, tag)
        recent = HandwritingRecognizer.recentLanguages(context)
        language = tag
    }

    val allLanguages = stringResource(R.string.tools_hw_all_languages)
    val copyText = stringResource(R.string.tools_hw_copy_text)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Recent languages switch in one tap; the search button (always visible) opens the full list.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                recent.forEach { tag ->
                    FilterChip(selected = tag == language, onClick = { choose(tag) }, label = { Text(chipName(tag, recent), maxLines = 1) },
                        leadingIcon = if (tag == language) { { LucideGlyph(Lucide.Check, Modifier.size(16.dp), Sage) } } else null,
                        modifier = Modifier.testTag("hw-language-$tag"))
                }
            }
            IconButton(onClick = { choosing = true }, Modifier.testTag("hw-all-languages").semantics { contentDescription = allLanguages }) {
                LucideGlyph(Lucide.Search, Modifier.size(20.dp), ChromeInk)
            }
        }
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { onReplace(text.trim()) }, enabled = text.isNotBlank(), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.tools_hw_replace), maxLines = 1) }
            OutlinedButton(onClick = { onAdd(text.trim()) }, enabled = text.isNotBlank(), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.tools_hw_add_as_text), maxLines = 1) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onCopy(text.trim()) }, enabled = text.isNotBlank(), modifier = Modifier.testTag("hw-copy").semantics { contentDescription = copyText }) {
                LucideGlyph(Lucide.Copy, Modifier.size(20.dp), if (text.isNotBlank()) ChromeInk else ChromeMuted)
            }
        }
    }

    if (choosing) LanguagePickerDialog(language, recent, ::choose) { choosing = false }
}

/** The full language list: search by native name, name in the app language or tag; recent languages first. */
@Composable
private fun LanguagePickerDialog(selected: String, recent: List<String>, onChoose: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = HandwritingRecognizer.languages
    val matches = remember(query) { all.filter { (tag, name) -> matchesSearch(query, name, localName(tag), tag) } }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tools_hw_language_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("hw-language-search"), singleLine = true,
                    placeholder = { Text(stringResource(R.string.tools_hw_search_languages)) },
                    leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), ChromeMuted) })
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    if (query.isBlank()) {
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

private val Sage = Color(0xFF2F7A68)

/** "English" instead of "English (United States)", unless another recent language shares that base language. */
private fun chipName(tag: String, recent: List<String>): String {
    val base = Locale.forLanguageTag(tag).language
    if (recent.count { Locale.forLanguageTag(it).language == base } > 1) return displayName(tag)
    val locale = Locale.forLanguageTag(tag)
    return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
}

/** The language's name in the app language (the JVM default, set by AppLocales). */
private fun localName(tag: String): String =
    Locale.forLanguageTag(tag).let { it.getDisplayName(Locale.getDefault()) }.replaceFirstChar { it.titlecase(Locale.getDefault()) }

private fun displayName(tag: String): String =
    HandwritingRecognizer.languages.firstOrNull { it.first == tag }?.second ?: Locale.forLanguageTag(tag).displayName
