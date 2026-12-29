package com.allient.folio.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val FolderInk: Color get() = com.allient.folio.FolioColors.Ink
private val FolderMuted: Color get() = com.allient.folio.FolioColors.Muted
/** Saved folder colour IDs, each drawn as [BookCloth.of]; labels come from [folderColorName]. A colour can also be "#RRGGBB". */
internal val FolderColorIds = listOf("sage", "blue", "lavender", "rose", "peach", "sand")
/** Saved folder style IDs; labels come from [folderStyleName]. */
internal val FolderStyleIds = listOf("classic", "papers", "tabbed", "open", "mosaic")

/** Whether another folder has [name]. Two can share one already (synced or restored): [existing] may keep its own, or its colour could not be changed. */
internal fun folderNameTaken(name: String, existing: NoteFolder?, folders: List<NoteFolder>): Boolean =
    !name.trim().equals(existing?.name?.trim(), ignoreCase = true) && folders.any { it.id != existing?.id && it.name.trim().equals(name.trim(), ignoreCase = true) }

/** Shared by notebook and reader libraries; appearance is part of the saved folder. */
@Composable
fun FolderEditorDialog(
    existing: NoteFolder? = null,
    folders: List<NoteFolder>,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
    contentPreview: (@Composable (Modifier) -> Unit)? = null,
    colours: CoverColourBook = CoverColourBook(),
) {
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var color by rememberSaveable(existing?.id) { mutableStateOf(existing?.color ?: "sage") }
    var style by rememberSaveable(existing?.id) { mutableStateOf(existing?.style ?: "classic") }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val duplicate = folderNameTaken(name, existing, folders)
    val valid = name.isNotBlank() && !duplicate
    val submit = { attempted = true; if (valid) onSave(name.trim(), color, style) }
    val artwork: @Composable (String, Modifier) -> Unit = { selectedStyle, modifier ->
        // Its pages are white, so they lie on a ground of their own.
        if (selectedStyle == "mosaic" && contentPreview != null) Box(modifier.background(com.allient.folio.FolioColors.Well, RoundedCornerShape(12)).padding(3.dp)) { contentPreview(Modifier.fillMaxSize()) }
        else FolderArtwork(color, selectedStyle, modifier)
    }
    // Asked of the screen, outside the dialog: the keyboard must not turn one layout into the other.
    val screen = LocalWindowInfo.current.containerSize
    val sideways = screen.width > screen.height && with(LocalDensity.current) { screen.width.toDp() } >= 640.dp
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding().padding(16.dp), contentAlignment = Alignment.Center) {
            val pad = if (maxWidth < 440.dp) 20.dp else 24.dp
            com.allient.folio.FolioDialogSurface(Modifier.widthIn(max = if (sideways) 760.dp else 480.dp).fillMaxWidth().heightIn(max = maxHeight).testTag("folder-editor")) {
                Column {
                    Text(stringResource(if (existing == null) Res.string.home_new_folder else Res.string.folder_title_edit), Modifier.padding(start = pad, end = pad, top = 22.dp, bottom = 6.dp).semantics { heading() },
                        color = FolderInk, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                    // The folder as the library shows it: what is chosen changes it at once.
                    val folder: @Composable (Modifier) -> Unit = { modifier ->
                        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.padding(top = if (sideways) 0.dp else 18.dp).size(150.dp, 111.dp), contentAlignment = Alignment.Center) {
                                artwork(style, if (style == "mosaic") Modifier.size(86.dp, 111.dp) else Modifier.fillMaxSize())
                            }
                            StyleRow(style, { style = it }, artwork, Modifier.padding(top = 16.dp))
                        }
                    }
                    val colors: @Composable (Modifier) -> Unit = { modifier -> CoverColours("folder-color", BookCloth.stored(color).ifEmpty { "sage" }, colours, modifier) { color = it } }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = pad)) {
                        FolderName(name, { name = it; attempted = false }, when {
                            duplicate -> stringResource(Res.string.folder_duplicate)
                            attempted && name.isBlank() -> stringResource(Res.string.folder_name_required)
                            else -> null
                        }, submit)
                        if (sideways) Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) { folder(Modifier.weight(1f)); colors(Modifier.width(300.dp)) }
                        else { folder(Modifier.fillMaxWidth()); colors(Modifier.fillMaxWidth().padding(top = 12.dp)) }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = pad, end = pad, top = 10.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss, Modifier.heightIn(min = 48.dp).testTag("folder-cancel")) { Text(stringResource(Res.string.home_cancel), color = FolderMuted) }
                        Button(onClick = submit, enabled = valid, modifier = Modifier.heightIn(min = 48.dp).testTag("folder-save"), contentPadding = PaddingValues(horizontal = 22.dp)) {
                            Text(stringResource(if (existing == null) Res.string.folder_create else Res.string.folder_save_changes), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** The name, over everything else. [problem] is said only when there is one. */
@Composable
private fun FolderName(name: String, onName: (String) -> Unit, problem: String?, onDone: () -> Unit) {
    val label = stringResource(Res.string.folder_name_label)
    val text = LocalTextStyle.current.copy(fontSize = 17.sp, lineHeight = 24.sp)
    OutlinedTextField(name, onName, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("folder-name").semantics { contentDescription = label }, textStyle = text,
        placeholder = { Text(label, color = FolderMuted, style = text) },
        supportingText = problem?.let { { Text(it) } },
        singleLine = true, shape = RoundedCornerShape(12.dp), isError = problem != null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = com.allient.folio.FolioColors.Line, focusedTextColor = FolderInk, unfocusedTextColor = FolderInk))
}

/** Every style in one row, each a small drawing in the chosen colour: they show what they are, so their names are only spoken. */
@Composable
private fun StyleRow(chosen: String, onStyle: (String) -> Unit, artwork: @Composable (String, Modifier) -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Row(modifier.widthIn(max = 380.dp).fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FolderStyleIds.forEach { id ->
            val on = chosen == id
            val label = stringResource(Res.string.folder_style_description, folderStyleName(id))
            val shape = RoundedCornerShape(12.dp)
            Box(Modifier.weight(1f).height(60.dp).clip(shape).then(if (on) Modifier.background(accent.copy(alpha = .1f)).border(2.dp, accent, shape) else Modifier)
                .selectable(on, role = Role.RadioButton, onClick = { onStyle(id) }).testTag("folder-style-$id").semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                artwork(id, if (id == "mosaic") Modifier.size(33.dp, 42.dp) else Modifier.size(48.dp, 36.dp))
            }
        }
    }
}

/** Resolution-independent artwork shared by the editor preview and saved library cards. */
@Composable
fun FolderArtwork(color: String, style: String, modifier: Modifier = Modifier) {
    // The same cloth as the spines of the notebooks inside it.
    val tint = BookCloth.of(color)
    Canvas(modifier) {
        // The drawing has air at its sides; stretched out to them, a folder lines up with its name and its neighbours.
        val w = size.width / .9f; val h = size.height
        translate(left = -w * .055f) {
        val back = Path().apply {
            moveTo(w * .06f, h * .25f); quadraticTo(w * .06f, h * .1f, w * .17f, h * .1f)
            lineTo(w * .38f, h * .1f); lineTo(w * .48f, h * .24f)
            lineTo(w * .84f, h * .24f); quadraticTo(w * .94f, h * .24f, w * .94f, h * .38f)
            lineTo(w * .94f, h * .82f); quadraticTo(w * .94f, h * .94f, w * .84f, h * .94f)
            lineTo(w * .16f, h * .94f); quadraticTo(w * .06f, h * .94f, w * .06f, h * .82f); close()
        }
        drawPath(back, tint.copy(red = tint.red * .83f, green = tint.green * .87f, blue = tint.blue * .88f))
        if (style == "papers" || style == "open") {
            drawRoundRect(Color(0xFFEAF0E8), Offset(w * .16f, h * .29f), Size(w * .68f, h * .55f), CornerRadius(w * .035f))
            drawRoundRect(Color.White, Offset(w * .2f, h * .34f), Size(w * .66f, h * .5f), CornerRadius(w * .035f))
        }
        val front = Path().apply {
            val top = if (style == "open") .48f else .4f
            moveTo(w * .13f, h * top); lineTo(w * .87f, h * top)
            quadraticTo(w * .98f, h * top, w * .96f, h * (top + .13f))
            lineTo(w * .91f, h * .84f); quadraticTo(w * .9f, h * .94f, w * .81f, h * .94f)
            lineTo(w * .16f, h * .94f); quadraticTo(w * .07f, h * .94f, w * .06f, h * .84f)
            lineTo(w * (if (style == "open") .015f else .06f), h * (top + .12f))
            quadraticTo(w * .04f, h * top, w * .13f, h * top); close()
        }
        drawPath(front, tint)
        drawPath(front, Color.White.copy(alpha = .2f), style = Stroke(1.dp.toPx()))
        if (style == "tabbed") {
            drawRoundRect(Color.White.copy(alpha = .75f), Offset(w * .23f, h * .55f), Size(w * .42f, h * .16f), CornerRadius(w * .025f))
            drawLine(FolderInk.copy(alpha = .3f), Offset(w * .29f, h * .63f), Offset(w * .57f, h * .63f), 1.dp.toPx())
        }
        }
    }
}
