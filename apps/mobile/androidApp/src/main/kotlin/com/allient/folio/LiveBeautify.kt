package com.allient.folio

import android.widget.Toast
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Switch
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** How long a tap on Beautify waits to know whether the language is here before it offers the download. */
private const val READY_WAIT_MS = 300L
/** How long the pen has to rest before what was written is read. */
private const val PAUSE_MS = 600L
/** The same for scripts written under a headline, which is drawn after the word: reading earlier gets half a word. */
private const val HEADLINE_PAUSE_MS = 1300L

/** Devanagari (Hindi, Marathi, Nepali, Sanskrit), Bengali and Assamese, and Gurmukhi hang their letters from a line drawn last. */
internal fun beautifyPauseMs(language: String): Long {
    val tag = language.lowercase()
    return if (tag.substringBefore('-') in setOf("hi", "mr", "ne", "sa", "bn", "as", "pa") && "latn" !in tag) HEADLINE_PAUSE_MS else PAUSE_MS
}
/** The script a language is written in ("Deva", "Latn"), from its tag. */
internal fun languageScript(tag: String): String = android.icu.util.ULocale.addLikelySubtags(android.icu.util.ULocale.forLanguageTag(tag)).script

/** The script most of [text]'s letters are in ("Deva", "Latn"); null when it has no letters. */
internal fun textScript(text: String): String? = text.codePoints().toArray().filter(Character::isLetter)
    .groupingBy { android.icu.lang.UScript.getShortName(android.icu.lang.UScript.getScript(it)) }.eachCount().maxByOrNull { it.value }?.key

/**
 * One line read in the [first] language and, for writing that mixes two (issue #16), in the [second] ("" for none).
 * ML Kit gives no score to compare the two readings (always null, checked on the tablet), so the script decides: a
 * model that reads the line in the other language's script means that language was written; a model for a script
 * other than Latin reads Latin too ("lol" in Hindi gives "lol") while a Latin model turns any other script into Latin
 * letters ("t"), so when each reads its own script the non-Latin one is trusted. Otherwise, and between two languages
 * of one script, the first language wins. The second reading is skipped when the first already settles it.
 */
internal suspend fun readMixed(first: String, second: String, read: suspend (language: String) -> String?): String? {
    fun readable(text: String?) = text != null && text.any(Char::isLetterOrDigit)
    val firstText = read(first)
    if (second.isEmpty()) return firstText
    val firstScript = languageScript(first)
    val secondScript = languageScript(second)
    if (firstScript == secondScript && readable(firstText)) return firstText
    val firstRead = firstText?.let(::textScript)
    if (readable(firstText) && firstScript != "Latn" && firstRead == firstScript) return firstText
    val secondText = read(second)
    if (!readable(secondText)) return firstText
    if (!readable(firstText)) return secondText
    val secondRead = textScript(secondText!!)
    return when {
        firstRead == secondScript && firstScript != secondScript -> secondText
        secondRead == firstScript -> firstText
        firstRead == firstScript && secondRead == secondScript && firstScript == "Latn" -> secondText
        else -> firstText
    }
}

/**
 * One written line read with [readMixed]. With a second language a line may hold words of both (issue #16), which one
 * model reads badly as a whole: each word is read on its own too, and when the words come out in different scripts
 * their own readings are used, joined by spaces. A line in one script keeps the whole reading, which has more context.
 */
internal suspend fun readLine(strokes: List<InkStroke>, first: String, second: String, read: suspend (List<InkStroke>, String) -> String?): String? {
    val whole = readMixed(first, second) { read(strokes, it) }
    if (second.isEmpty()) return whole
    val words = HandwritingLayout.words(strokes)
    if (words.size < 2) return whole
    val parts = words.mapNotNull { word -> readMixed(first, second) { read(word, it) }?.takeIf { text -> text.any(Char::isLetterOrDigit) } }
    return if (parts.mapNotNull(::textScript).toSet().size > 1) parts.joinToString(" ") else whole
}

/** A stroke taller than this (of 960 page units) is a drawing or a long line, not handwriting; more on a small page. */
private const val TALLEST_LETTER = 96f
/** What a finger still writes as a letter, on the screen: on a phone an ordinary "H" is over [TALLEST_LETTER]. */
private const val TALLEST_LETTER_DP = 110f

/** The tallest letter, in page units, on a page [pageHeightDp] tall shown at [zoom]. */
internal fun tallestLetter(pageHeightDp: Float, zoom: Float): Float =
    if (pageHeightDp > 0f && zoom > 0f) maxOf(TALLEST_LETTER, TALLEST_LETTER_DP * 960f / (pageHeightDp * zoom)) else TALLEST_LETTER

/** The written lines among [fresh] strokes that may be read as text: no shapes, highlighting or drawing-sized ink. */
internal fun beautifyLines(fresh: List<InkStroke>, tallest: Float = TALLEST_LETTER): List<List<InkStroke>> {
    val ink = fresh.filter { it.points.isNotEmpty() && !it.filled && it.engine != "shape-v1" && !it.brush.contains("Highlight", ignoreCase = true) }
    return HandwritingLayout.lines(ink).filter { line -> line.none { stroke -> (stroke.points.maxOf { it.y } - stroke.points.minOf { it.y }) * 960f > tallest } }
}

/** A word Beautify replaced: its own ink, and the ids of the text box or letters it became. */
internal class BeautifyDone(val strokes: List<InkStroke>, val made: List<String>)

/** How many replaced words a later sign can still join. */
private const val REMEMBERED_WORDS = 8

/** Whether [mark], written against a word that is already text and read alone as [text], is a word itself and not a sign or a stroke added to it. */
internal fun isOwnWord(mark: List<InkStroke>, text: String?): Boolean {
    if (text == null || text.count(Char::isLetterOrDigit) < 2) return false
    val points = mark.flatMap { it.points }
    val width = (points.maxOf { it.x } - points.minOf { it.x }) * 600f
    val height = (points.maxOf { it.y } - points.minOf { it.y }) * 960f
    // Two letters side by side; a sign that happens to read as letters is a flat line or a tall stroke.
    return mark.size > 1 && width > height * .6f && height > width * .12f
}

/** The first line that can be read: its strokes and what they say. */
internal class BeautifyRead(val strokes: List<InkStroke>, val text: String)

/** [text] without accents or case, to tell a word read with its accent from the same word read without it. */
private fun plain(text: String) = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()

/**
 * Reads the first of [lines] that says something. A line that says nothing (an accent or a dot drawn well above its
 * word counts as a line of its own, and an eraser leaves bits of the word it cut) never keeps the words after it from
 * being read. The next line is read alone and, when the line before it was unreadable, together with it: the two are
 * one word when they read the same apart from accents ("sera" and "será"); otherwise what was left over is not part
 * of the word. [order] puts strokes back in the order they were written. Null when none of the lines reads.
 */
internal suspend fun readBeautifyLines(lines: List<List<InkStroke>>, order: (InkStroke) -> Int, read: suspend (List<InkStroke>) -> String?): BeautifyRead? {
    fun readable(text: String?) = text != null && text.any(Char::isLetterOrDigit)
    var unread = emptyList<InkStroke>()
    for (candidate in lines) {
        val alone = read(candidate)
        if (unread.isNotEmpty()) {
            val joined = (unread + candidate).sortedBy(order)
            val together = read(joined)
            if (readable(together) && (!readable(alone) || plain(together!!) == plain(alone!!))) return BeautifyRead(joined, together!!)
        }
        if (readable(alone)) return BeautifyRead(candidate, alone!!)
        unread = candidate
    }
    return null
}

/**
 * Beautify while writing: after a short rest of the pen, the ink written since it was turned on is read on the device, line
 * by line, and replaced with text. Each replacement is one undo step, and ink that was undone back, was already there, or
 * could not be read is left alone. A language that is not downloaded yet is never fetched from here.
 * [handled] holds the ids of the strokes to leave as they are; [replace] puts [text] in place of [strokes].
 * It draws nothing: the rail button shows the mode is on, and problems are told in a toast.
 */
@Composable
internal fun LiveBeautify(
    page: NotebookPage, handled: MutableSet<String>, editable: (InkStroke) -> Boolean, writing: () -> Boolean, tallest: () -> Float = { TALLEST_LETTER },
    replace: (strokes: List<InkStroke>, text: String, replacing: List<String>) -> List<String>,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val apply by rememberUpdatedState(replace)
    fun tell(message: Int) = Toast.makeText(context, resources.getString(message), Toast.LENGTH_LONG).show()
    // The first reading loads the model, which takes much longer than the rest: do it before there is anything to read.
    LaunchedEffect(Unit) {
        try {
            val language = HandwritingRecognizer.language(context)
            // Without the language, BeautifyButton offers the download.
            if (HandwritingRecognizer.isDownloaded(language)) HandwritingRecognizer.recognize(listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f), InkPoint(.12f, .12f, .5f)))), language)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppAnalytics.recordError(error, "live_beautify")
        }
    }
    // Set after a line is replaced: the lines still waiting were written before it, so they need no new pause.
    val more = remember { BooleanArray(1) }
    // The last words replaced: their own ink and the ids of what they became, so a sign added to one later is read with it.
    val done = remember { ArrayDeque<BeautifyDone>() }
    // Any change to the page restarts the wait, so nothing is read while the writing goes on.
    LaunchedEffect(page.id, page.strokes) {
        val next = more[0].also { more[0] = false }
        val fresh = page.strokes.filter { it.id !in handled && editable(it) }
        if (fresh.isEmpty()) return@LaunchedEffect
        val language = HandwritingRecognizer.language(context)
        val wanted = HandwritingRecognizer.secondLanguage(context)
        val pause = maxOf(beautifyPauseMs(language), if (wanted.isEmpty()) 0L else beautifyPauseMs(wanted))
        if (!next || writing()) do delay(pause) while (writing())
        try {
            if (!HandwritingRecognizer.isDownloaded(language)) { tell(R.string.editor_beautify_needs_language); return@LaunchedEffect }
            // A second language still downloading is left out until it is there.
            val second = wanted.takeIf { it.isNotEmpty() && HandwritingRecognizer.isDownloaded(it) }.orEmpty()
            val lines = beautifyLines(fresh, tallest())
            // What is not handwriting stays ink and is not looked at again.
            if (lines.isEmpty()) { handled += fresh.map { it.id }; return@LaunchedEffect }
            // A sign added to a word that is already text (issue #16): the word's own ink and the sign are read again together.
            done.removeAll { word -> word.made.none { id -> page.texts.any { it.id == id } || page.strokes.any { it.id == id } } }
            for (line in lines) {
                val word = done.lastOrNull { HandwritingLayout.belongsTo(line, it.strokes) } ?: continue
                // A smaller word written against a bigger one is not a sign of it: joined, its ink would be gone.
                if (isOwnWord(line, readLine(line, language, second) { ink, tag -> HandwritingRecognizer.recognize(ink, tag).firstOrNull() })) continue
                if (writing()) return@LaunchedEffect
                val joined = word.strokes + line
                val text = readLine(joined, language, second) { ink, tag -> HandwritingRecognizer.recognize(ink, tag).firstOrNull() }
                if (writing()) return@LaunchedEffect
                if (text == null || text.none(Char::isLetterOrDigit)) continue
                handled += line.map { it.id }
                done.remove(word)
                more[0] = true
                done += BeautifyDone(joined, apply(joined, text, word.made))
                return@LaunchedEffect
            }
            val order = page.strokes.withIndex().associate { it.value.id to it.index }
            val read = readBeautifyLines(lines, { order[it.id] ?: 0 }) { strokes -> readLine(strokes, language, second) { ink, tag -> HandwritingRecognizer.recognize(ink, tag).firstOrNull() } }
            if (writing()) return@LaunchedEffect
            if (read == null) { handled += lines.flatten().map { it.id }; return@LaunchedEffect }
            handled += read.strokes.map { it.id }
            // One line per change; the change restarts this and takes the next line.
            more[0] = true
            done += BeautifyDone(read.strokes, apply(read.strokes, read.text, emptyList()))
            while (done.size > REMEMBERED_WORDS) done.removeFirst()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppAnalytics.recordError(error, "live_beautify")
            tell(R.string.tools_hw_read_failed)
        }
    }
}

/** The rail button, like the laser's: one tap turns Beautify on, another offers the font and the way off. */
@Composable
internal fun BeautifyButton(on: Boolean, onChange: (Boolean) -> Unit, /** On, but another tool has the page: a tap goes back to writing. */ waiting: Boolean, ink: Boolean, onInk: (Boolean) -> Unit, size: Float, onSize: (Float) -> Unit,
    /** Only one of the buttons on the screen looks whether the language is there. */ checks: Boolean = true) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var sizing by remember { mutableStateOf(false) }
    var languages by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(HandwritingRecognizer.language(context)) }
    var seconds by remember { mutableStateOf(false) }
    var second by remember { mutableStateOf(HandwritingRecognizer.secondLanguage(context)) }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var face by remember { mutableStateOf(HandFont.saved(context)) }
    var setup by rememberSaveable { mutableStateOf(false) }
    suspend fun ready() = try { HandwritingRecognizer.isDownloaded(HandwritingRecognizer.language(context)) } catch (error: CancellationException) { throw error } catch (_: Exception) { false }
    // Left on, but the language is not on this device.
    LaunchedEffect(Unit) { if (checks && on && !ready()) setup = true }
    Box {
        InkRailButton(InkIcon.Beautify, stringResource(R.string.editor_beautify_short), {
            if (waiting) onChange(true) else if (on) { face = HandFont.saved(context); menu = true } else scope.launch {
                // On a new install ML Kit takes seconds to answer the first time: the window opens meanwhile, so the tap is never silent.
                if (withTimeoutOrNull(READY_WAIT_MS) { ready() } == true) onChange(true) else setup = true
            }
        }, selected = on && !waiting)
        // No penPressureFilter here, as in the laser menu: it swallows the pen lifting, so a pen tap never clicks.
        DropdownMenu(menu && on, { menu = false }) {
            DropdownMenuItem({
                Column {
                    Text(stringResource(R.string.editor_font), style = MaterialTheme.typography.labelMedium, color = ChromeMuted)
                    Text(fontName(face), fontFamily = remember(face) { face.family(context) }, fontSize = 20.sp, color = ChromeInk)
                }
            }, { menu = false; picking = true }, Modifier.testTag("beautify-font"))
            // One size for everything written: otherwise each piece is sized to the writing, which changes every time the pen lifts.
            DropdownMenuItem({
                Column {
                    Text(stringResource(R.string.editor_beautify_size), style = MaterialTheme.typography.labelMedium, color = ChromeMuted)
                    Text(if (size > 0f) size.toInt().toString() else stringResource(R.string.editor_beautify_size_auto), fontSize = 16.sp, color = ChromeInk)
                }
            }, { menu = false; sizing = true }, Modifier.testTag("beautify-size"))
            // The language the writing is read in; another one than the phone's, Hindi for example, is chosen here.
            DropdownMenuItem({
                Column {
                    Text(stringResource(R.string.tools_hw_language), style = MaterialTheme.typography.labelMedium, color = ChromeMuted)
                    Text(displayName(language), fontSize = 16.sp, color = ChromeInk)
                }
            }, { language = HandwritingRecognizer.language(context); menu = false; languages = true }, Modifier.testTag("beautify-language"))
            // For writing that mixes two languages, Hindi and English for example (issue #16): each line is read in both.
            DropdownMenuItem({
                Column {
                    Text(stringResource(R.string.editor_beautify_second_language), style = MaterialTheme.typography.labelMedium, color = ChromeMuted)
                    Text(second.takeIf { it.isNotEmpty() }?.let(::displayName) ?: stringResource(R.string.editor_beautify_second_none), fontSize = 16.sp, color = ChromeInk)
                }
            }, { second = HandwritingRecognizer.secondLanguage(context); menu = false; seconds = true }, Modifier.testTag("beautify-second-language"))
            // Letters as ink: each letter becomes a shape of ink in the font, not a text box, so it erases and moves like ink.
            DropdownMenuItem({ Text(stringResource(R.string.editor_beautify_ink), color = ChromeInk) }, { onInk(!ink) }, Modifier.testTag("beautify-ink"),
                trailingIcon = { Switch(ink, null) })
            DropdownMenuItem({ Text(stringResource(R.string.editor_beautify_off), color = MaterialTheme.colorScheme.primary) },
                { menu = false; onChange(false) }, Modifier.testTag("beautify-off"))
        }
    }
    if (setup) BeautifySetupDialog({ language = HandwritingRecognizer.language(context); setup = false; onChange(true) }, { setup = false; onChange(false) })
    // Outside the menu, which closes when this opens.
    if (picking) FontPicker(face, { face = it; HandFont.save(context, it) }, { picking = false })
    if (sizing) androidx.compose.material3.AlertDialog({ sizing = false }, title = { Text(stringResource(R.string.editor_beautify_size)) },
        text = {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0f, 14f, 18f, 24f, 32f, 44f).forEach { choice ->
                    androidx.compose.material3.FilterChip(size == choice, { onSize(choice); sizing = false },
                        { Text(if (choice > 0f) choice.toInt().toString() else stringResource(R.string.editor_beautify_size_auto)) }, Modifier.testTag("beautify-size-${choice.toInt()}"))
                }
            }
        }, confirmButton = { androidx.compose.material3.TextButton({ sizing = false }) { Text(stringResource(R.string.tools_close)) } })
    // Picking a language is asking for it: the model comes down now, so the writing is read at once.
    fun fetch(tag: String) = scope.launch {
        try {
            if (!HandwritingRecognizer.isDownloaded(tag)) {
                android.widget.Toast.makeText(context, resources.getString(R.string.tools_hw_downloading, displayName(tag)), android.widget.Toast.LENGTH_LONG).show()
                HandwritingRecognizer.recognize(listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f), InkPoint(.12f, .12f, .5f)))), tag)
            }
        } catch (error: CancellationException) { throw error
        } catch (error: Exception) { AppAnalytics.recordError(error, "live_beautify_language"); android.widget.Toast.makeText(context, resources.getString(R.string.tools_hw_download_failed), android.widget.Toast.LENGTH_LONG).show() }
    }
    if (languages) LanguagePickerDialog(language, HandwritingRecognizer.recentLanguages(context), { tag ->
        languages = false; language = tag; HandwritingRecognizer.setLanguage(context, tag); fetch(tag)
    }, { languages = false })
    if (seconds) LanguagePickerDialog(second, HandwritingRecognizer.recentLanguages(context).filter { it != language }, { tag ->
        seconds = false; second = if (tag == language) "" else tag; HandwritingRecognizer.setSecondLanguage(context, second); if (second.isNotEmpty()) fetch(second)
    }, { seconds = false }, noneLabel = stringResource(R.string.editor_beautify_second_none), onNone = { seconds = false; second = ""; HandwritingRecognizer.setSecondLanguage(context, "") })
}

/**
 * [choice], or Kalam when [choice] is one of the bundled handwritten fonts and [text] is Devanagari: Kalam is the only one
 * that draws it, so Hindi is not left to a mix of fallback fonts. Fonts the user added, and the phone's own, are kept.
 */
internal fun fontCovering(@Suppress("UNUSED_PARAMETER") context: android.content.Context, text: String, choice: FontChoice): FontChoice {
    val devanagari = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.DEVANAGARI }
    return if (devanagari && choice.hand != null && choice.hand != HandFont.Kalam && !choice.isUserFont) FontChoice(hand = HandFont.Kalam) else choice
}
