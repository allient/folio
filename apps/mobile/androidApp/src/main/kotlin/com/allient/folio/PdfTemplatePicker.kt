package com.allient.folio

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.home.TileTint
import com.allient.folio.home.rememberTileHighlight
import com.allient.folio.home.tileFrame
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Sage: Color get() = FolioColors.Sage
private val Ink: Color get() = FolioColors.Ink
private val Cream: Color get() = FolioColors.Sidebar

/**
 * Holds the PDF session the picker opens on a worker. A session offered after the screen has gone (Close, rotation, the
 * process being recreated while it loaded) is closed at once, so its renderer and cache copy never leak; one offered
 * before is closed by [dispose].
 */
internal class PdfSessionHolder {
    private var session: NotebookFiles.PdfSession? = null
    private var disposed = false

    /** False when the screen is gone: [opened] has been closed. */
    @Synchronized fun offer(opened: NotebookFiles.PdfSession): Boolean {
        if (disposed) { opened.close(); return false }
        session = opened
        return true
    }

    /** Closing waits for a page being drawn, so [run] defaults to a worker thread. */
    fun dispose(run: (Runnable) -> Unit = { Thread(it).start() }) {
        val open = synchronized(this) { disposed = true; session.also { session = null } }
        if (open != null) run(Runnable { open.close() })
    }
}

/**
 * Choose pages of a PDF as templates: a grid of every page (thumbnails drawn lazily on a worker, only while on screen),
 * a selection circle on each, **Import n** for the chosen ones. One page makes one template; several make several, in page
 * order. A refused file (too large, corrupt, encrypted) is reported through [onError] and the picker closes.
 */
@Composable
internal fun PdfTemplatePicker(uri: android.net.Uri, files: NotebookFiles, templates: CustomTemplates, onImported: () -> Unit, onError: (Throwable) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var session by remember(uri) { mutableStateOf<NotebookFiles.PdfSession?>(null) }
    val holder = remember(uri) { PdfSessionHolder() }
    // Room left in the library: Select all and the taps stop there, so Import never fails on the limit.
    var room by remember { mutableIntStateOf(CustomTemplates.MAX) }
    var chosen by rememberSaveable(uri.toString()) { mutableStateOf(IntArray(0)) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        try {
            // Handed to the holder inside the worker, so cancelling while it loads cannot leak the session.
            val opened = withContext(Dispatchers.IO) { room = templates.room(); files.openPdfSession(uri).takeIf { holder.offer(it) } }
            session = opened
            if (opened == null) onClose()
        }
        catch (error: CancellationException) { throw error }
        catch (error: Throwable) { onError(error); onClose() }
    }
    DisposableEffect(uri) { onDispose { holder.dispose() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) { PenReach {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(.94f).fillMaxHeight(.9f).clip(RoundedCornerShape(24.dp)).background(Cream).testTag("template-pdf-picker")) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp).testTag("template-pdf-close")) { Text(stringResource(R.string.template_pdf_close), fontSize = 15.sp, color = Sage) }
                Text(stringResource(R.string.template_pdf_title), Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = Ink, textAlign = TextAlign.Center)
                // The primary action, as the Create button of the New note sheet: a filled sage pill, soft and muted until a page is chosen.
                val importLabel = if (chosen.isEmpty()) stringResource(R.string.template_pdf_import_none) else pluralStringResource(R.plurals.template_pdf_import_pages, chosen.size, chosen.size)
                val canImport = chosen.isNotEmpty() && session != null
                Box(Modifier.testTag("pdf-template-import")) {
                    Button(
                        enabled = canImport && !busy, modifier = Modifier.height(48.dp).testTag("template-pdf-import").semantics { contentDescription = importLabel },
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Sage, contentColor = FolioColors.OnAccent, disabledContainerColor = if (busy) Sage else Sage.copy(alpha = .16f), disabledContentColor = if (busy) FolioColors.OnAccent else Ink.copy(alpha = .4f)),
                        onClick = {
                            val open = session ?: return@Button
                            if (busy) return@Button
                            busy = true
                            scope.launch {
                                try { withContext(Dispatchers.IO) { templates.addPdfPages(open, chosen.sorted()) }; onImported(); onClose() }
                                catch (error: CancellationException) { throw error }
                                catch (error: Throwable) { busy = false; onError(error) }
                            }
                        },
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp).testTag("pdf-template-importing"), color = FolioColors.OnAccent, strokeWidth = 2.dp)
                        else Text(importLabel, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            HorizontalDivider(color = FolioColors.Hairline)
            val open = session
            if (open == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Sage) }
            else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { chosen = IntArray(minOf(open.pageCount, room)) { it } }, modifier = Modifier.heightIn(min = 48.dp).testTag("template-pdf-all")) { Text(stringResource(R.string.template_pdf_select_all), fontSize = 14.sp, color = Sage) }
                    TextButton(enabled = chosen.isNotEmpty(), onClick = { chosen = IntArray(0) }, modifier = Modifier.heightIn(min = 48.dp).testTag("template-pdf-clear")) { Text(stringResource(R.string.template_pdf_clear), fontSize = 14.sp, color = if (chosen.isNotEmpty()) Sage else Ink.copy(alpha = .4f)) }
                    Text(stringResource(R.string.template_pdf_selected, chosen.size), Modifier.weight(1f).padding(end = 8.dp).testTag("template-pdf-count"), fontSize = 13.sp, lineHeight = 16.sp, color = Ink.copy(alpha = .7f), textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                }
                if (room < open.pageCount) Text(stringResource(R.string.template_pdf_room, room), Modifier.padding(horizontal = 16.dp), fontSize = 12.sp, lineHeight = 16.sp, color = Ink.copy(alpha = .6f))
                LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items((0 until open.pageCount).toList(), key = { it }) { index ->
                        val on = index in chosen
                        val thumbnail by produceState<Bitmap?>(null, open, index) { value = withContext(Dispatchers.IO) { runCatching { open.thumbnail(index, 220) }.getOrNull() } }
                        val label = stringResource(if (on) R.string.template_pdf_page_selected else R.string.template_pdf_page, index + 1)
                        val source = remember { MutableInteractionSource() }
                        val highlight = rememberTileHighlight(source)
                        // No ripple on the cell: the page stays white and unchanged; only a light tint over the page itself shows a touch.
                        Column(Modifier.clickable(interactionSource = source, indication = null, role = Role.Checkbox) { chosen = if (on) chosen.filter { it != index }.toIntArray() else if (chosen.size < room) chosen + index else chosen }
                            .semantics { contentDescription = label; selected = on }.testTag("template-pdf-page-$index")) {
                            Box(Modifier.fillMaxWidth().aspectRatio(.72f).background(FolioColors.Page).tileFrame(on, highlight, Sage), contentAlignment = Alignment.Center) {
                                thumbnail?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
                                Box(Modifier.align(Alignment.BottomCenter).padding(6.dp).size(24.dp).clip(CircleShape).background(if (on) Sage else FolioColors.Page).border(1.5.dp, Sage, CircleShape), contentAlignment = Alignment.Center) {
                                    if (on) Icon(Lucide.Check, null, Modifier.size(15.dp), tint = FolioColors.OnAccent)
                                }
                                TileTint(highlight, Sage)
                            }
                            Text("${index + 1}", Modifier.fillMaxWidth().padding(top = 4.dp), fontSize = 12.sp, lineHeight = 16.sp, color = if (on) Sage else Ink, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    } }
}
