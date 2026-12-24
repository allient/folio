package com.allient.folio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.LucideGlyph
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.upload_as
import com.allient.folio.desktop.resources.upload_book
import com.allient.folio.desktop.resources.upload_book_what
import com.allient.folio.desktop.resources.upload_choose
import com.allient.folio.desktop.resources.upload_folder
import com.allient.folio.desktop.resources.upload_folio
import com.allient.folio.desktop.resources.upload_folio_what
import com.allient.folio.desktop.resources.upload_notebook
import com.allient.folio.desktop.resources.upload_notebook_what
import com.allient.folio.desktop.resources.upload_office
import com.allient.folio.desktop.resources.upload_office_look
import com.allient.folio.desktop.resources.upload_office_text
import com.allient.folio.desktop.resources.upload_title
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.NotebookText
import org.jetbrains.compose.resources.stringResource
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
