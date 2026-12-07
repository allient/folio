package com.allient.folio

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Sage = Color(0xFF2F7A68)
private val Ink = Color(0xFF1E2B28)
private val Cream = Color(0xFFF6F1E6)

/**
 * Choose pages of a PDF as templates: a grid of every page (thumbnails drawn lazily on a worker, only while on screen),
 * a selection circle on each, **Import n** for the chosen ones. One page makes one template; several make several, in page
 * order. A refused file (too large, corrupt, encrypted) is reported through [onError] and the picker closes.
 */
@Composable
internal fun PdfTemplatePicker(uri: android.net.Uri, files: NotebookFiles, templates: CustomTemplates, onImported: () -> Unit, onError: (Throwable) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var session by remember(uri) { mutableStateOf<NotebookFiles.PdfSession?>(null) }
    val holder = remember(uri) { arrayOfNulls<NotebookFiles.PdfSession>(1) }
    var chosen by rememberSaveable(uri.toString()) { mutableStateOf(IntArray(0)) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        try { session = withContext(Dispatchers.IO) { files.openPdfSession(uri) }.also { holder[0] = it } }
        catch (error: CancellationException) { throw error }
        catch (error: Throwable) { onError(error); onClose() }
    }
    // Closing waits for a page being drawn, so it is done off the main thread.
    DisposableEffect(uri) { onDispose { val open = holder[0]; if (open != null) Thread { open.close() }.start() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(.94f).fillMaxHeight(.9f).clip(RoundedCornerShape(24.dp)).background(Cream).testTag("template-pdf-picker")) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp).testTag("template-pdf-close")) { Text(stringResource(R.string.template_pdf_close), fontSize = 15.sp, color = Sage) }
                Text(stringResource(R.string.template_pdf_title), Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = Ink, textAlign = TextAlign.Center)
                TextButton(enabled = chosen.isNotEmpty() && session != null && !busy, modifier = Modifier.heightIn(min = 48.dp).testTag("template-pdf-import"), onClick = {
                    val open = session ?: return@TextButton
                    busy = true
                    scope.launch {
                        try { withContext(Dispatchers.IO) { templates.addPdfPages(open, chosen.sorted()) }; onImported(); onClose() }
                        catch (error: CancellationException) { throw error }
                        catch (error: Throwable) { busy = false; onError(error) }
                    }
                }) { Text(stringResource(R.string.template_pdf_import, chosen.size), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (chosen.isNotEmpty() && !busy) Sage else Ink.copy(alpha = .4f)) }
            }
            HorizontalDivider(color = Color(0xFFE6E1D6))
            val open = session
            if (open == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Sage) }
            else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { chosen = IntArray(open.pageCount) { it } }, modifier = Modifier.heightIn(min = 48.dp).testTag("template-pdf-all")) { Text(stringResource(R.string.template_pdf_select_all), fontSize = 14.sp, color = Sage) }
                    TextButton(enabled = chosen.isNotEmpty(), onClick = { chosen = IntArray(0) }, modifier = Modifier.heightIn(min = 48.dp).testTag("template-pdf-clear")) { Text(stringResource(R.string.template_pdf_clear), fontSize = 14.sp, color = if (chosen.isNotEmpty()) Sage else Ink.copy(alpha = .4f)) }
                    Text(stringResource(R.string.template_pdf_hint), Modifier.weight(1f).padding(start = 8.dp), fontSize = 12.sp, lineHeight = 16.sp, color = Ink.copy(alpha = .6f), textAlign = TextAlign.End)
                }
                LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items((0 until open.pageCount).toList(), key = { it }) { index ->
                        val on = index in chosen
                        val thumbnail by produceState<Bitmap?>(null, open, index) { value = withContext(Dispatchers.IO) { runCatching { open.thumbnail(index, 220) }.getOrNull() } }
                        val label = stringResource(if (on) R.string.template_pdf_page_selected else R.string.template_pdf_page, index + 1)
                        Column(Modifier.clickable(role = Role.Checkbox) { chosen = if (on) chosen.filter { it != index }.toIntArray() else (chosen + index) }
                            .semantics { contentDescription = label; selected = on }.testTag("template-pdf-page-$index")) {
                            Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(6.dp)).background(Color.White).border(if (on) 2.dp else 1.dp, if (on) Sage else Color(0xFFD9D3C5), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                                thumbnail?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
                                Box(Modifier.align(Alignment.BottomCenter).padding(6.dp).size(24.dp).clip(CircleShape).background(if (on) Sage else Color.White.copy(alpha = .85f)).border(1.5.dp, Sage, CircleShape), contentAlignment = Alignment.Center) {
                                    if (on) Icon(Lucide.Check, null, Modifier.size(15.dp), tint = Color.White)
                                }
                            }
                            Text("${index + 1}", Modifier.fillMaxWidth().padding(top = 4.dp), fontSize = 12.sp, lineHeight = 16.sp, color = Ink, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
