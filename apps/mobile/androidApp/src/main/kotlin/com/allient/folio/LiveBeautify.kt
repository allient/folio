package com.allient.folio

import android.widget.Toast
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
/** The rest before the writer's own ink is tidied. */
private const val TIDY_PAUSE_MS = 1500L
/** A stroke taller than this (of 960 page units) is a drawing or a long line, not handwriting. */
private const val TALLEST_LETTER = 96f

/** The written lines among [fresh] strokes that may be read as text: no shapes, highlighting or drawing-sized ink. */
internal fun beautifyLines(fresh: List<InkStroke>): List<List<InkStroke>> {
    val ink = fresh.filter { it.points.isNotEmpty() && !it.filled && it.engine != "shape-v1" && !it.brush.contains("Highlight", ignoreCase = true) }
    return HandwritingLayout.lines(ink).filter { line -> line.none { stroke -> (stroke.points.maxOf { it.y } - stroke.points.minOf { it.y }) * 960f > TALLEST_LETTER } }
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
    /** Set to tidy the writer's own ink instead of reading it: gets the written strokes after a longer rest. */
    tidy: ((List<InkStroke>) -> Unit)? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val apply by rememberUpdatedState(replace)
    fun tell(message: Int) = Toast.makeText(context, resources.getString(message), Toast.LENGTH_LONG).show()
    // The first reading loads the model, which takes much longer than the rest: do it before there is anything to read.
    LaunchedEffect(tidy == null) {
        if (tidy != null) return@LaunchedEffect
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
    val applyTidy by rememberUpdatedState(tidy)
    LaunchedEffect(page.id, page.strokes, tidy == null) {
        val next = more[0].also { more[0] = false }
        val fresh = page.strokes.filter { it.id !in handled && editable(it) }
        if (fresh.isEmpty()) return@LaunchedEffect
        if (!next || writing()) do delay(PAUSE_MS) while (writing())
        applyTidy?.let { move ->
            // Moving ink under a pen that is still on the same line would split it, so wait longer than for text.
            do delay(TIDY_PAUSE_MS - PAUSE_MS) while (writing())
            val written = beautifyLines(fresh).flatten()
            handled += fresh.map { it.id }
            if (written.isNotEmpty()) move(written)
            return@LaunchedEffect
        }
        val language = HandwritingRecognizer.language(context)
        try {
            if (!HandwritingRecognizer.isDownloaded(language)) { tell(R.string.editor_beautify_needs_language); return@LaunchedEffect }
            val line = beautifyLines(fresh).firstOrNull()
            // What is not handwriting stays ink and is not looked at again.
            if (line == null) { handled += fresh.map { it.id }; return@LaunchedEffect }
            val text = HandwritingRecognizer.recognize(line, language).firstOrNull()
            if (writing()) return@LaunchedEffect
            handled += line.map { it.id }
            // One line per change; the change restarts this and takes the next line.
            if (text != null && text.any(Char::isLetterOrDigit)) { more[0] = true; apply(line, text) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppAnalytics.recordError(error, "live_beautify")
            tell(R.string.tools_hw_read_failed)
        }
    }
}

/** The rail button, like the laser's: one tap turns Beautify on, another offers the style, the font and the way off. */
@Composable
internal fun BeautifyButton(on: Boolean, onChange: (Boolean) -> Unit, tidy: Boolean, onTidy: (Boolean) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var face by remember { mutableStateOf(HandFont.saved(context)) }
    Box {
        InkRailButton(InkIcon.Beautify, stringResource(R.string.editor_beautify_short), {
            if (on) { face = HandFont.saved(context); menu = true } else onChange(true)
        }, selected = on)
        // No penPressureFilter here, as in the laser menu: it swallows the pen lifting, so a pen tap never clicks.
        DropdownMenu(menu && on, { menu = false }) {
            listOf(false to R.string.editor_beautify_text, true to R.string.editor_beautify_mine).forEach { (mine, label) ->
                DropdownMenuItem({ Text(stringResource(label), color = ChromeInk) }, { onTidy(mine) },
                    Modifier.testTag(if (mine) "beautify-mine" else "beautify-text").semantics { selected = tidy == mine },
                    leadingIcon = { RadioButton(tidy == mine, null) })
            }
            if (!tidy) DropdownMenuItem({
                Column {
                    Text(stringResource(R.string.editor_font), style = MaterialTheme.typography.labelMedium, color = ChromeMuted)
                    Text(fontName(face), fontFamily = remember(face) { face.family(context) }, fontSize = 20.sp, color = ChromeInk)
                }
            }, { menu = false; picking = true }, Modifier.testTag("beautify-font"))
            DropdownMenuItem({ Text(stringResource(R.string.editor_beautify_off), color = MaterialTheme.colorScheme.primary) },
                { menu = false; onChange(false) }, Modifier.testTag("beautify-off"))
        }
    }
    // Outside the menu, which closes when this opens.
    if (picking) FontPicker(face, { face = it; HandFont.save(context, it) }, { picking = false })
}
