@file:OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class)
package com.allient.folio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.TextContentTokenizer
import org.readium.r2.shared.publication.services.content.content
import org.readium.r2.shared.util.tokenizer.TextUnit
import java.util.Locale

/** A sentence and where it stands: [anchor] for a PDF, [locator] for an EPUB, whose [paragraph] numbers the block it is in. */
internal class SpokenLine(val text: String, val part: Int, val anchor: String? = null, val locator: Locator? = null, val paragraph: Int = 0)

/** What is read: a book handed over one [part] at a time (a page of a PDF, a chapter of an EPUB), null past its end. */
internal interface SpokenBook {
    val language: String?
    suspend fun part(index: Int): List<SpokenLine>?
    /** The part read [by] steps after [index]; one that [part] has nothing for past either end. */
    fun next(index: Int, by: Int): Int = index + by
}

/** A PDF, page by page, in the order the person put them. A scanned page is recognized on the device first, as **Recognize scanned page** does. */
internal class SpokenPdf(private val session: PdfReaderSession) : SpokenBook {
    override val language: String? = null
    override fun next(index: Int, by: Int) = session.order.next(index, by) ?: -1
    override suspend fun part(index: Int): List<SpokenLine>? {
        if (index !in 0 until session.pageCount) return null
        val lines = withContext(Dispatchers.IO) { session.sentences(index) }
        if (lines.isNotEmpty()) return lines
        val words = try { session.recognize(index) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { 0 }
        return if (words == 0) emptyList() else withContext(Dispatchers.IO) { session.sentences(index) }
    }
}

/** An EPUB from [start] on: part 0 is the rest of the chapter on screen, each next part the chapter after it. */
internal class SpokenEpub(private val publication: Publication, private val start: Locator) : SpokenBook {
    override val language: String? get() = publication.metadata.languages.firstOrNull()
    private val first = publication.readingOrder.indexOfFirst { it.url().isEquivalent(start.href) }.coerceAtLeast(0)
    override suspend fun part(index: Int): List<SpokenLine>? = withContext(Dispatchers.Default) {
        val link = publication.readingOrder.getOrNull(first + index) ?: return@withContext null
        val from = if (index == 0) start else publication.locatorFromLink(link) ?: return@withContext emptyList()
        val content = publication.content(from) ?: return@withContext null
        val cut = TextContentTokenizer(language = publication.metadata.language, unit = TextUnit.Sentence)
        val lines = mutableListOf<SpokenLine>(); val items = content.iterator(); var paragraph = 0
        while (items.hasNext()) {
            val element = items.next()
            if (!element.locator.href.isEquivalent(from.href)) break
            paragraph++
            cut.tokenize(element).filterIsInstance<Content.TextElement>().flatMap { it.segments }
                .filter { segment -> segment.text.any(Char::isLetterOrDigit) }
                .forEach { lines += SpokenLine(it.text.trim().take(SpokenText.LONGEST * 5), index, locator = it.locator, paragraph = paragraph) }
        }
        lines
    }
}

/** A passage alone, as part [at] of its book. */
internal class SpokenPassage(private val whole: SpokenBook, private val at: Int, private val lines: List<SpokenLine>) : SpokenBook {
    override val language: String? get() = whole.language
    override suspend fun part(index: Int): List<SpokenLine>? = lines.takeIf { index == at }
}

/**
 * Reads a book aloud with the voices installed on the device. Only offline voices are used, so the words of a book never
 * leave it: a voice that needs the network is never picked, even when it is the only one for the language.
 */
internal class ReadAloud(context: Context, private val scope: CoroutineScope, /** The book, to remember the language picked for it. */ private val bookId: String? = null) {
    enum class Problem { NoVoice, NoText }

    private val context = context.applicationContext
    private val settings = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var engine: TextToSpeech? = null
    private var book: SpokenBook? = null
    private var lines: List<SpokenLine> = emptyList()
    private var at = 0
    private var job: Job? = null
    private var utterance = 0
    private var focus: AudioFocusRequest? = null

    var open by mutableStateOf(false); private set
    var playing by mutableStateOf(false); private set
    var line by mutableStateOf<SpokenLine?>(null); private set
    var problem by mutableStateOf<Problem?>(null); private set
    /** A passage has been read to its end; [goOn] reads the book from there. */
    var passageRead by mutableStateOf(false); private set
    private var passage = ""
    private var whole: SpokenBook? = null
    var speed by mutableFloatStateOf(settings.getFloat("readAloudSpeed", 1f)); private set
    /** The language a missing voice was looked for in. */
    var language by mutableStateOf(""); private set

    /** The languages with an offline voice on this device, by their names; empty until the voices are known. */
    var languages by mutableStateOf<List<Locale>>(emptyList()); private set
    /** The language picked for this book, or null: the book's own. */
    var picked by mutableStateOf(settings.getString("readAloudLanguage.$bookId", null)); private set
    /** What Automatic reads in: the language the book says or is written in. */
    var found by mutableStateOf<Locale?>(null); private set
    private var firstPart = 0

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String?) = Unit
        override fun onDone(id: String?) { scope.launch { if (playing && id == "$utterance") step(1) } }
        @Deprecated("Deprecated in Java") override fun onError(id: String?) = onError(id, 0)
        override fun onError(id: String?, code: Int) { scope.launch { if (id == "$utterance") pause() } }
    }
    private val focusChange = AudioManager.OnAudioFocusChangeListener { change -> if (change < 0) scope.launch { pause() } }

    /** Reads from [part] on, after the words of [after] when they are given. */
    fun start(source: SpokenBook, part: Int, after: String = "") {
        close(); book = source; open = true; playing = true; firstPart = part
        job = scope.launch {
            if (!prepare(source, part)) return@launch
            val next = if (after.isEmpty()) 0 else source.part(part)?.let { found -> afterPassage(found.map { it.text }, after) to found.size }?.let { (at, size) -> if (at < size) at else -1 } ?: 0
            if (next < 0) enter(source.next(part, 1), first = true) else enter(part, first = true, from = next)
        }
    }

    /** Reads only the words of [text], which stand in [part] of [source] at [anchor] or [locator]. */
    fun startPassage(source: SpokenBook, part: Int, text: String, anchor: String? = null, locator: Locator? = null) {
        val lines = SpokenText.sentences(text).map { SpokenLine(it.text, part, anchor, locator) }
        start(SpokenPassage(source, part, lines), part)
        whole = source; passage = text
    }

    fun goOn() { val source = whole ?: return; val part = lines.getOrNull(at)?.part ?: return; start(source, part, passage) }

    /** The voice for the book's language. False when there is none, which [problem] then says. */
    private suspend fun prepare(source: SpokenBook, part: Int): Boolean {
        val ready = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
        engine = tts
        if (!ready.await()) { fail(Problem.NoVoice); return false }
        tts.setOnUtteranceProgressListener(listener)
        val sample = if (source.language != null) "" else generateSequence(part) { source.next(it, 1) }.take(5).firstNotNullOfOrNull { source.part(it)?.takeIf { lines -> lines.isNotEmpty() } }
            ?.joinToString(" ") { it.text }?.take(2000).orEmpty()
        val locale = Locale.forLanguageTag(source.language ?: detect(sample) ?: Locale.getDefault().toLanguageTag())
        found = locale
        languages = offlineLanguages(withContext(Dispatchers.IO) { runCatching { tts.voices }.getOrNull().orEmpty() })
        tts.setSpeechRate(speed)
        tts.setAudioAttributes(attributes)
        return useVoice(tts)
    }

    /** Takes the voice for the language picked, or for the book's own when none is or its voice is gone. */
    private suspend fun useVoice(tts: TextToSpeech): Boolean {
        val locale = languages.firstOrNull { it.language == picked } ?: found ?: Locale.getDefault()
        language = locale.getDisplayLanguage(Locale.getDefault())
        val voice = withContext(Dispatchers.IO) { offlineVoice(runCatching { tts.voices }.getOrNull().orEmpty(), runCatching { tts.defaultVoice }.getOrNull(), locale) }
        if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS) { fail(Problem.NoVoice); return false }
        return true
    }

    /** Reads this book in [wanted] from now on, or in its own language with null; the sentence being read starts again. */
    fun speakIn(wanted: Locale?) {
        val tts = engine ?: return
        if (languages.isEmpty()) return
        picked = wanted?.language
        if (bookId != null) settings.edit().putString("readAloudLanguage.$bookId", picked).apply()
        if (problem == Problem.NoText) return
        if (problem == Problem.NoVoice) { problem = null; playing = true }
        utterance++; tts.stop(); job?.cancel()
        job = scope.launch { if (useVoice(tts)) { if (lines.isEmpty()) enter(firstPart, first = true) else if (!passageRead) speak() } }
    }

    private fun fail(what: Problem) { problem = what; playing = false; line = null }

    /** Goes to a part, over those with nothing to read, and speaks its first sentence (its last one going back). */
    private suspend fun enter(part: Int, first: Boolean, last: Boolean = false, from: Int = 0) {
        val source = book ?: return
        var index = part
        while (true) {
            val found = source.part(index)
            if (found == null) { if (first && line == null) fail(Problem.NoText) else { pause(); if (!last && whole != null) passageRead = true; if (!last) at = lines.lastIndex.coerceAtLeast(0) }; return }
            if (found.isNotEmpty()) { lines = found; at = if (last) found.lastIndex else if (index == part) from.coerceIn(found.indices) else 0; break }
            index = source.next(index, if (last) -1 else 1)
        }
        speak()
    }

    private fun speak() {
        val now = lines.getOrNull(at) ?: return
        line = now; passageRead = false
        if (!playing) return
        if (!takeFocus()) { playing = false; return }
        if (engine?.speak(now.text, TextToSpeech.QUEUE_FLUSH, null, "${++utterance}") != TextToSpeech.SUCCESS) pause()
    }

    /** One sentence on or back, into the next or previous part when this one ends. */
    fun step(by: Int) {
        val part = lines.getOrNull(at)?.part ?: return
        if (at + by in lines.indices) { at += by; speak(); return }
        utterance++; engine?.stop(); job?.cancel()
        job = scope.launch { enter((book ?: return@launch).next(part, by), first = false, last = by < 0) }
    }

    fun toggle() { if (playing) pause() else if (problem == null) { playing = true; speak() } }

    fun pause() { if (!playing) return; playing = false; utterance++; engine?.stop(); giveFocus() }

    fun faster(value: Float) {
        speed = value; settings.edit().putFloat("readAloudSpeed", value).apply()
        engine?.setSpeechRate(value)
        if (playing) speak()
    }

    fun close() {
        open = false; playing = false; job?.cancel(); utterance++
        engine?.let { it.stop(); it.shutdown() }; engine = null
        book = null; lines = emptyList(); at = 0; line = null; problem = null; languages = emptyList(); found = null; passageRead = false; whole = null; passage = ""; giveFocus()
    }

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    @Suppress("DEPRECATION")
    private fun takeFocus(): Boolean = if (Build.VERSION.SDK_INT >= 26) {
        val request = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setOnAudioFocusChangeListener(focusChange).build().also { focus = it }
        audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_FAILED
    } else audio.requestAudioFocus(focusChange, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_FAILED

    @Suppress("DEPRECATION")
    private fun giveFocus() { if (Build.VERSION.SDK_INT >= 26) focus?.let(audio::abandonAudioFocusRequest) else audio.abandonAudioFocus(focusChange) }

    companion object {
        private fun offline(voice: Voice) = !voice.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()

        /** The languages that have a voice installed that works without a network, sorted by their names. */
        fun offlineLanguages(voices: Collection<Voice>): List<Locale> =
            voices.filter(::offline).map { it.locale.language }.filter { it.isNotEmpty() }.distinct().map { Locale.forLanguageTag(it) }.sortedBy(::languageName)

        /** The best installed voice for [locale] that works without a network: the one chosen in Android's settings if it does. */
        fun offlineVoice(voices: Collection<Voice>, chosen: Voice?, locale: Locale): Voice? {
            val usable = voices.filter { offline(it) && it.locale.language == locale.language }
            val country = locale.country.ifEmpty { Locale.getDefault().takeIf { it.language == locale.language }?.country.orEmpty() }
            return usable.firstOrNull { it.name == chosen?.name && (locale.country.isEmpty() || it.locale.country == locale.country) }
                ?: usable.maxWithOrNull(compareBy<Voice> { it.locale.country == country }.thenBy { it.quality }.thenByDescending { it.name })
        }

        /** The language [text] is written in, or null when it is too short or unclear. Runs on the device. */
        private suspend fun detect(text: String): String? {
            if (text.count(Char::isLetter) < 20) return null
            val identifier = LanguageIdentification.getClient(LanguageIdentificationOptions.Builder().setConfidenceThreshold(.5f).build())
            return try { identifier.identifyLanguage(text).await().takeIf { it != "und" } }
            catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
            finally { identifier.close() }
        }
    }
}

/** The one bar of reading aloud: a sentence back, play or pause, a sentence on, the speed, and the way out. */
@Composable
internal fun ReadAloudBar(voice: ReadAloud, onVoices: () -> Unit, modifier: Modifier = Modifier) =
    Surface(modifier.widthIn(max = 460.dp).testTag("read-aloud"), shape = RoundedCornerShape(20.dp), color = FolioColors.Surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 6.dp) {
        val problem = voice.problem
        if (problem != null) Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (problem == ReadAloud.Problem.NoText) stringResource(R.string.read_aloud_no_text) else stringResource(R.string.read_aloud_no_voice, voice.language),
                Modifier.weight(1f, fill = false), fontSize = 14.sp, color = ChromeInk)
            if (problem == ReadAloud.Problem.NoVoice) LanguageButton(voice, onVoices)
            if (problem == ReadAloud.Problem.NoVoice) TextButton(onVoices, Modifier.testTag("read-aloud-voices")) { Text(stringResource(R.string.read_aloud_voices)) }
            InkToolButton(InkIcon.Close, stringResource(R.string.read_aloud_close), voice::close, Modifier.testTag("read-aloud-close"), buttonSize = 48.dp)
        } else Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (voice.passageRead) TextButton(voice::goOn, Modifier.height(48.dp).testTag("read-aloud-go-on")) { Text(stringResource(R.string.read_aloud_go_on)) }
            else InkToolButton(InkIcon.Previous, stringResource(R.string.read_aloud_back), { voice.step(-1) }, Modifier.testTag("read-aloud-back"), enabled = voice.line != null, buttonSize = 48.dp)
            InkToolButton(if (voice.playing) InkIcon.Pause else InkIcon.Play, stringResource(if (voice.playing) R.string.editor_pause else R.string.editor_play), voice::toggle,
                Modifier.testTag("read-aloud-play"), buttonSize = 48.dp)
            InkToolButton(InkIcon.Next, stringResource(R.string.read_aloud_next), { voice.step(1) }, Modifier.testTag("read-aloud-next"), enabled = voice.line != null && !voice.passageRead, buttonSize = 48.dp)
            SpeedButton(voice.speed, voice::faster, "read-aloud-speed")
            LanguageButton(voice, onVoices)
            InkToolButton(InkIcon.Close, stringResource(R.string.read_aloud_close), voice::close, Modifier.testTag("read-aloud-close"), buttonSize = 48.dp)
        }
    }

private fun languageName(locale: Locale): String = locale.getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** The language a book is read in, by its letters; opens the ones this device has a voice for. */
@Composable
private fun LanguageButton(voice: ReadAloud, onVoices: () -> Unit) {
    val own = voice.found ?: return
    if (voice.languages.isEmpty()) return
    var choosing by remember { mutableStateOf(false) }
    val picked = voice.languages.firstOrNull { it.language == voice.picked }
    val label = stringResource(R.string.read_aloud_language, languageName(picked ?: own))
    Box {
        TextButton({ choosing = true }, Modifier.widthIn(min = 48.dp).height(48.dp).testTag("read-aloud-language").semantics { contentDescription = label }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text((picked ?: own).language.uppercase(Locale.ROOT), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        DropdownMenu(choosing, { choosing = false }) {
            @Composable fun choice(name: String, on: Boolean, tag: String, language: Locale?) = DropdownMenuItem({ Text(name, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) },
                { choosing = false; if (!on) voice.speakIn(language) }, Modifier.testTag("read-aloud-language-$tag").semantics { selected = on },
                trailingIcon = if (on) ({ InkSymbol(InkIcon.Saved, Modifier.size(20.dp)) }) else null)
            choice(stringResource(R.string.read_aloud_automatic, languageName(own)), picked == null, "auto", null)
            HorizontalDivider(color = ChromeLine)
            voice.languages.forEach { choice(languageName(it), it == picked, it.language, it) }
            HorizontalDivider(color = ChromeLine)
            DropdownMenuItem({ Text(stringResource(R.string.read_aloud_voices)) }, { choosing = false; onVoices() })
        }
    }
}

/** The speed of a voice or a recording, as a number that opens the others. */
@Composable
internal fun SpeedButton(speed: Float, onSpeed: (Float) -> Unit, tag: String, modifier: Modifier = Modifier) = Box(modifier) {
    var choosing by remember { mutableStateOf(false) }
    val label = stringResource(R.string.playback_speed, speedLabel(speed))
    TextButton({ choosing = true }, Modifier.widthIn(min = 64.dp).height(48.dp).testTag(tag).semantics { contentDescription = label }) {
        Text(speedLabel(speed), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    DropdownMenu(choosing, { choosing = false }) {
        SpokenText.speeds.forEach { value ->
            DropdownMenuItem({ Text(speedLabel(value), fontWeight = if (value == speed) FontWeight.SemiBold else FontWeight.Normal) }, { choosing = false; onSpeed(value) },
                Modifier.semantics { selected = value == speed }, trailingIcon = if (value == speed) ({ InkSymbol(InkIcon.Saved, Modifier.size(20.dp)) }) else null)
        }
    }
}

internal fun speedLabel(speed: Float): String = java.text.NumberFormat.getNumberInstance().format(speed) + "×"
