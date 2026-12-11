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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** How long the pen has to rest before what was written is read. */
private const val PAUSE_MS = 600L
/** The same for scripts written under a headline, which is drawn after the word: reading earlier gets half a word. */
private const val HEADLINE_PAUSE_MS = 1300L

/** Devanagari (Hindi, Marathi, Nepali, Sanskrit), Bengali and Assamese, and Gurmukhi hang their letters from a line drawn last. */
internal fun beautifyPauseMs(language: String): Long {
    val tag = language.lowercase()
    return if (tag.substringBefore('-') in setOf("hi", "mr", "ne", "sa", "bn", "as", "pa") && "latn" !in tag) HEADLINE_PAUSE_MS else PAUSE_MS
}
/** A stroke taller than this (of 960 page units) is a drawing or a long line, not handwriting. */
private const val TALLEST_LETTER = 96f

/** The written lines among [fresh] strokes that may be read as text: no shapes, highlighting or drawing-sized ink. */
internal fun beautifyLines(fresh: List<InkStroke>): List<List<InkStroke>> {
    val ink = fresh.filter { it.points.isNotEmpty() && !it.filled && it.engine != "shape-v1" && !it.brush.contains("Highlight", ignoreCase = true) }
    return HandwritingLayout.lines(ink).filter { line -> line.none { stroke -> (stroke.points.maxOf { it.y } - stroke.points.minOf { it.y }) * 960f > TALLEST_LETTER } }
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
    page: NotebookPage, handled: MutableSet<String>, editable: (InkStroke) -> Boolean, writing: () -> Boolean,
    replace: (strokes: List<InkStroke>, text: String) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val apply by rememberUpdatedState(replace)
    fun tell(message: Int) = Toast.makeText(context, resources.getString(message), Toast.LENGTH_LONG).show()
    // The first reading loads the model, which takes much longer than the rest: do it before there is anything to read.
    LaunchedEffect(Unit) {
        try {
            val language = HandwritingRecognizer.language(context)
            if (!HandwritingRecognizer.isDownloaded(language)) tell(R.string.editor_beautify_needs_language)
            else HandwritingRecognizer.recognize(listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f), InkPoint(.12f, .12f, .5f)))), language)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppAnalytics.recordError(error, "live_beautify")
        }
    }
    // Set after a line is replaced: the lines still waiting were written before it, so they need no new pause.
    val more = remember { BooleanArray(1) }
    // Any change to the page restarts the wait, so nothing is read while the writing goes on.
    LaunchedEffect(page.id, page.strokes) {
        val next = more[0].also { more[0] = false }
        val fresh = page.strokes.filter { it.id !in handled && editable(it) }
        if (fresh.isEmpty()) return@LaunchedEffect
        val language = HandwritingRecognizer.language(context)
        val pause = beautifyPauseMs(language)
        if (!next || writing()) do delay(pause) while (writing())
        try {
            if (!HandwritingRecognizer.isDownloaded(language)) { tell(R.string.editor_beautify_needs_language); return@LaunchedEffect }
            val lines = beautifyLines(fresh)
            // What is not handwriting stays ink and is not looked at again.
            if (lines.isEmpty()) { handled += fresh.map { it.id }; return@LaunchedEffect }
            val order = page.strokes.withIndex().associate { it.value.id to it.index }
            val read = readBeautifyLines(lines, { order[it.id] ?: 0 }) { HandwritingRecognizer.recognize(it, language).firstOrNull() }
            if (writing()) return@LaunchedEffect
            if (read == null) { handled += lines.flatten().map { it.id }; return@LaunchedEffect }
            handled += read.strokes.map { it.id }
            // One line per change; the change restarts this and takes the next line.
            more[0] = true; apply(read.strokes, read.text)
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
internal fun BeautifyButton(on: Boolean, onChange: (Boolean) -> Unit, ink: Boolean, onInk: (Boolean) -> Unit, size: Float, onSize: (Float) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var sizing by remember { mutableStateOf(false) }
    var languages by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(HandwritingRecognizer.language(context)) }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var face by remember { mutableStateOf(HandFont.saved(context)) }
    Box {
        InkRailButton(InkIcon.Beautify, stringResource(R.string.editor_beautify_short), {
            if (on) { face = HandFont.saved(context); menu = true } else onChange(true)
        }, selected = on)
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
            // Letters as ink: each letter becomes a shape of ink in the font, not a text box, so it erases and moves like ink.
            DropdownMenuItem({ Text(stringResource(R.string.editor_beautify_ink), color = ChromeInk) }, { onInk(!ink) }, Modifier.testTag("beautify-ink"),
                trailingIcon = { Switch(ink, null) })
            DropdownMenuItem({ Text(stringResource(R.string.editor_beautify_off), color = MaterialTheme.colorScheme.primary) },
                { menu = false; onChange(false) }, Modifier.testTag("beautify-off"))
        }
    }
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
    if (languages) LanguagePickerDialog(language, HandwritingRecognizer.recentLanguages(context), { tag ->
        languages = false; language = tag; HandwritingRecognizer.setLanguage(context, tag)
        // Picking it is asking for it: the model comes down now, so the writing is read at once.
        scope.launch {
            try {
                if (!HandwritingRecognizer.isDownloaded(tag)) {
                    android.widget.Toast.makeText(context, resources.getString(R.string.tools_hw_downloading, displayName(tag)), android.widget.Toast.LENGTH_LONG).show()
                    HandwritingRecognizer.recognize(listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f), InkPoint(.12f, .12f, .5f)))), tag)
                }
            } catch (error: CancellationException) { throw error
            } catch (error: Exception) { AppAnalytics.recordError(error, "live_beautify_language"); android.widget.Toast.makeText(context, resources.getString(R.string.tools_hw_download_failed), android.widget.Toast.LENGTH_LONG).show() }
        }
    }) { languages = false }
}

/**
 * [choice], or Kalam when [choice] is one of the bundled handwritten fonts and [text] is Devanagari: Kalam is the only one
 * that draws it, so Hindi is not left to a mix of fallback fonts. Fonts the user added, and the phone's own, are kept.
 */
internal fun fontCovering(@Suppress("UNUSED_PARAMETER") context: android.content.Context, text: String, choice: FontChoice): FontChoice {
    val devanagari = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.DEVANAGARI }
    return if (devanagari && choice.hand != null && choice.hand != HandFont.Kalam && !choice.isUserFont) FontChoice(hand = HandFont.Kalam) else choice
}
