package com.allient.folio.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.LucideGlyph
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.close
import com.allient.folio.desktop.resources.update_try
import com.allient.folio.desktop.resources.upload_added
import com.allient.folio.desktop.resources.upload_adding
import com.allient.folio.desktop.resources.upload_as
import com.allient.folio.desktop.resources.upload_book
import com.allient.folio.desktop.resources.upload_book_what
import com.allient.folio.desktop.resources.upload_choose
import com.allient.folio.desktop.resources.upload_failed
import com.allient.folio.desktop.resources.upload_folder
import com.allient.folio.desktop.resources.upload_folio
import com.allient.folio.desktop.resources.upload_folio_what
import com.allient.folio.desktop.resources.upload_not_taken
import com.allient.folio.desktop.resources.upload_notebook
import com.allient.folio.desktop.resources.upload_notebook_what
import com.allient.folio.desktop.resources.upload_office
import com.allient.folio.desktop.resources.upload_office_look
import com.allient.folio.desktop.resources.upload_office_text
import com.allient.folio.desktop.resources.upload_part
import com.allient.folio.desktop.resources.upload_sending
import com.allient.folio.desktop.resources.upload_some
import com.allient.folio.desktop.resources.upload_take_out
import com.allient.folio.desktop.resources.upload_title
import com.allient.folio.desktop.resources.upload_waiting
import com.allient.folio.desktop.resources.upload_whole
import com.allient.folio.desktop.resources.uploaded
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.NotebookText
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.X
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import java.awt.datatransfer.DataFlavor
import java.io.File

/** What a file becomes on the tablet. As `AddAs` in packages/viewer. */
internal enum class AddAs(val kinds: List<String>) {
    Book(listOf("pdf", "epub")), Notebook(listOf("pdf", "epub", "docx", "doc", "pptx", "ppt")), Folio(listOf("folio", "knotes"));

    companion object {
        /** [chosen], when the file can be that; else the one thing it can be, or null. */
        fun of(file: File, chosen: AddAs): AddAs? = file.extension.lowercase().let { kind -> chosen.takeIf { kind in it.kinds } ?: entries.firstOrNull { kind in it.kinds } }
    }
}

/** How the person wants files added: [editable] is for Word and PowerPoint, their text instead of their look. */
internal data class UploadWay(val to: AddAs = AddAs.Book, val editable: Boolean = false)

/** Asks what the files become; then the system's window chooses them. [folder]: where they go, when a folder is open. */
@Composable
internal fun UploadDialog(folder: String?, onChoose: (UploadWay) -> Unit, onClose: () -> Unit) {
    var way by remember { mutableStateOf(UploadWay()) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 640.dp).fillMaxWidth().testTag("upload-dialog")) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(stringResource(Res.string.upload_title), Modifier.semantics { heading() }, style = type(20, FontWeight.SemiBold, -.3f))
                Text(if (folder == null) stringResource(Res.string.upload_as) else stringResource(Res.string.upload_folder, folder), Modifier.padding(top = 4.dp, bottom = 16.dp), style = type(14), color = FolioColors.Muted)
                BoxWithConstraints {
                    val cards: @Composable (Modifier) -> Unit = { modifier ->
                        for (to in AddAs.entries) WayCard(to, way.to == to, modifier) { way = way.copy(to = to) }
                    }
                    if (maxWidth >= 480.dp) Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { cards(Modifier.weight(1f).fillMaxHeight()) }
                    else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { cards(Modifier.fillMaxWidth()) }
                }
                if (way.to == AddAs.Notebook) FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(stringResource(Res.string.upload_office), Modifier.padding(end = 4.dp), style = type(14, FontWeight.Medium), color = FolioColors.Muted)
                    LookChip(stringResource(Res.string.upload_office_look), !way.editable, "upload-look") { way = way.copy(editable = false) }
                    LookChip(stringResource(Res.string.upload_office_text), way.editable, "upload-text") { way = way.copy(editable = true) }
                }
                Row(Modifier.padding(top = 24.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
                    TextButton(onClose, Modifier.testTag("upload-cancel")) { Text(stringResource(Res.string.cancel)) }
                    Button({ onChoose(way) }, Modifier.testTag("upload-choose")) { Text(stringResource(Res.string.upload_choose)) }
                }
            }
        }
    }
}

@Composable
private fun WayCard(to: AddAs, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val icon: ImageVector; val title: String; val what: String; val kinds: String
    when (to) {
        AddAs.Book -> { icon = Lucide.BookOpen; title = stringResource(Res.string.upload_book); what = stringResource(Res.string.upload_book_what); kinds = "PDF, EPUB" }
        AddAs.Notebook -> { icon = Lucide.NotebookText; title = stringResource(Res.string.upload_notebook); what = stringResource(Res.string.upload_notebook_what); kinds = "PDF, EPUB, Word, PowerPoint" }
        AddAs.Folio -> { icon = Lucide.FileText; title = stringResource(Res.string.upload_folio); what = stringResource(Res.string.upload_folio_what); kinds = ".folio" }
    }
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.pressable(shape, Role.RadioButton, onClick).background(if (chosen) FolioColors.AccentSoft else FolioColors.Surface).border(if (chosen) 2.dp else 1.dp, if (chosen) FolioColors.Sage else FolioColors.Line, shape)
        .semantics { selected = chosen }.testTag("upload-${to.name.lowercase()}").padding(14.dp)) {
        LucideGlyph(icon, Modifier.size(20.dp), FolioColors.Sage)
        Text(title, Modifier.padding(top = 10.dp), style = type(15, FontWeight.SemiBold))
        Text(what, Modifier.padding(top = 2.dp), style = type(14))
        Text(kinds, Modifier.padding(top = 8.dp), style = type(13), color = FolioColors.Muted)
    }
}

@Composable
internal fun LookChip(label: String, chosen: Boolean, tag: String, onClick: () -> Unit) =
    Row(Modifier.heightIn(min = 36.dp).pressable(CircleShape, Role.RadioButton, onClick).background(if (chosen) FolioColors.AccentSoft else FolioColors.Surface).border(1.dp, if (chosen) FolioColors.Sage else FolioColors.Line, CircleShape)
        .semantics { selected = chosen }.testTag(tag).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, style = type(14, if (chosen) FontWeight.SemiBold else FontWeight.Medium)) }

/** The name a file is sent with: at most [limit] letters, cut before its kind. The tablet makes the title of it, so the start has to stay. As `sentName` in packages/viewer. */
internal fun sentName(name: String, limit: Int = 120): String {
    if (name.length <= limit) return name
    val (stem, kind) = pieces(name)
    return stem.take(limit - kind.length).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }.trimEnd() + kind
}
private fun pieces(name: String): Pair<String, String> { val dot = name.lastIndexOf('.'); return if (dot > 0 && name.length - dot <= 12) name.take(dot) to name.drop(dot) else name to "" }

/** All files as one. */
internal class UploadTotal(val done: Int, val failed: Int, val at: Int, val busy: Boolean, val percent: Int)
/** 100 only when each file that could be added is on the tablet. As `overall` in packages/viewer. */
internal fun uploadTotal(files: List<SentFile>): UploadTotal {
    val good = files.filter { it.result == null || it.result == Uploaded.Added }; val done = good.count { it.result != null }
    fun weight(file: SentFile) = file.size.coerceAtLeast(1).toDouble()
    val sent = good.sumOf { weight(it) * if (it.result != null) 1.0 else it.progress.toDouble() }
    val failed = files.size - good.size; val busy = done < good.size
    return UploadTotal(done, failed, (done + failed + 1).coerceAtMost(files.size), busy, if (busy) (sent * 100 / good.sumOf(::weight)).toInt().coerceIn(0, 99) else if (done > 0) 100 else 0)
}
private fun size(bytes: Double) = if (bytes < 1_000_000) "${(bytes / 1000).toInt().coerceAtLeast(1)} KB" else String.format(if (bytes < 10_000_000) "%.1f MB" else "%.0f MB", bytes / 1_000_000)

/** Lets files be dropped here; a frame says so while they are held over it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.takesFiles(onFiles: (List<File>) -> Boolean): Modifier {
    var over by remember { mutableStateOf(false) }
    val act by rememberUpdatedState(onFiles)
    val target = remember { object : DragAndDropTarget {
        override fun onEntered(event: DragAndDropEvent) { over = true }
        override fun onExited(event: DragAndDropEvent) { over = false }
        override fun onEnded(event: DragAndDropEvent) { over = false }
        override fun onDrop(event: DragAndDropEvent): Boolean {
            over = false
            return act(runCatching { event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*> }.getOrNull().orEmpty().filterIsInstance<File>())
        }
    } }
    val sage = FolioColors.Sage
    return dragAndDropTarget({ true }, target).drawWithContent { drawContent(); if (over) { val line = 3.dp.toPx(); drawRoundRect(sage, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(8.dp.toPx()), Stroke(line)) } }
}

/** The files on their way to the tablet, in a corner so that the library stays in use. As the panel of packages/viewer. */
@Composable
internal fun UploadsCard(state: DesktopState) {
    val files = state.uploads
    if (files.isEmpty() || state.connection == null && files.any { it.result == null }) return
    val total = uploadTotal(files); var open by remember { mutableStateOf(true) }
    Surface(Modifier.fillMaxWidth().testTag("uploads"), RoundedCornerShape(14.dp), FolioColors.Surface, FolioColors.Ink, shadowElevation = 6.dp, border = BorderStroke(1.dp, FolioColors.Line)) { Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).pressable(RoundedCornerShape(14.dp)) { open = !open }.testTag("uploads-fold").semantics { if (open) collapse { open = false; true } else expand { open = true; true } }.heightIn(min = 52.dp).padding(start = 16.dp, end = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(when {
                    total.busy -> stringResource(Res.string.upload_sending, total.at, files.size)
                    total.failed > 0 -> stringResource(Res.string.upload_some, total.done, total.failed)
                    else -> pluralStringResource(Res.plurals.uploaded, total.done, total.done)
                }, Modifier.weight(1f), style = type(14, FontWeight.SemiBold))
                if (total.busy || total.done > 0) Text("${total.percent}%", Modifier.testTag("uploads-percent"), style = type(14, FontWeight.SemiBold), color = FolioColors.Sage)
                LucideGlyph(Lucide.ChevronDown, Modifier.size(18.dp).rotate(if (open) 0f else 180f), FolioColors.Muted)
            }
            if (!total.busy) BarButton(Lucide.X, stringResource(Res.string.close), "uploads-close", state::clearUploads)
        }
        UploadBar(total.percent / 100f)
        if (open) Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) { for (file in files) key(file) { UploadRow(file, state) } }
    } }
}

@Composable
private fun UploadBar(part: Float?, modifier: Modifier = Modifier) {
    val bar = modifier.fillMaxWidth().height(4.dp)
    if (part == null) LinearProgressIndicator(bar, trackColor = FolioColors.Hairline) else LinearProgressIndicator({ part }, bar, trackColor = FolioColors.Hairline, gapSize = 0.dp, drawStopIndicator = { })
}

/** One line for the name, whose end and kind always show, and how far the file is. */
@Composable
private fun UploadRow(file: SentFile, state: DesktopState) = Row(Modifier.fillMaxWidth().testTag("upload-${file.file.name}").padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    val done = file.result == Uploaded.Added; val failed = file.result != null && !done
    Column(Modifier.weight(1f)) {
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = file.file.name }, verticalAlignment = Alignment.CenterVertically) {
            val (stem, kind) = pieces(file.file.name); val tail = if (stem.length > 16 && !stem[stem.length - 6].isLowSurrogate()) 6 else 0
            Text(stem.dropLast(tail), Modifier.weight(1f, false).clearAndSetSemantics { }, style = type(14, FontWeight.Medium), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            Text(stem.takeLast(tail) + kind, Modifier.clearAndSetSemantics { }, style = type(14, FontWeight.Medium), maxLines = 1, softWrap = false)
        }
        Text(when (file.result) {
            Uploaded.Added -> stringResource(Res.string.upload_added); Uploaded.WholeLibrary -> stringResource(Res.string.upload_whole); Uploaded.NotTaken -> stringResource(Res.string.upload_not_taken); Uploaded.Refused -> stringResource(Res.string.upload_failed)
            null -> if (file.waits) "${stringResource(Res.string.upload_waiting)}, ${size(file.size.toDouble())}" else if (file.progress >= 1f) stringResource(Res.string.upload_adding) else stringResource(Res.string.upload_part, size(file.size * file.progress.toDouble()), size(file.size.toDouble()))
        }, style = type(13), color = if (failed) FolioColors.Danger else FolioColors.Muted)
        // The tablet needs a while to make a notebook of a long document.
        if (!failed) UploadBar(if (done) 1f else if (file.progress >= 1f) null else file.progress, Modifier.padding(top = 6.dp))
    }
    if (done || file.result == null && !file.waits) Text(if (done) "100%" else "${(file.progress * 100).toInt().coerceAtMost(99)}%", style = type(13, FontWeight.Medium), color = FolioColors.Sage)
    Box(Modifier.size(32.dp), Alignment.Center) { when {
        done -> LucideGlyph(Lucide.Check, Modifier.size(18.dp), FolioColors.Sage)
        file.result == Uploaded.Refused -> SmallButton(Lucide.RefreshCw, stringResource(Res.string.update_try), "upload-retry-${file.file.name}") { state.retry(file) }
        file.result == null && file.waits -> SmallButton(Lucide.X, stringResource(Res.string.upload_take_out), "upload-out-${file.file.name}") { state.takeOut(file) }
    } }
}
