package com.allient.folio.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import com.allient.folio.LucideGlyph
import com.allient.folio.Notebook
import com.allient.folio.NotebookCovers
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.favorites
import com.allient.folio.desktop.resources.infinite_canvas
import com.allient.folio.desktop.resources.endless_page
import com.allient.folio.desktop.resources.items
import com.allient.folio.desktop.resources.live
import com.allient.folio.desktop.resources.note_open
import com.allient.folio.desktop.resources.note_options
import com.allient.folio.desktop.resources.pages
import com.allient.folio.desktop.resources.pdf_notebook
import com.allient.folio.desktop.resources.pdf_pages
import com.allient.folio.desktop.resources.show_in_folder
import com.allient.folio.desktop.resources.upload_here
import com.allient.folio.folioFontFamily
import com.allient.folio.home.FolderArtwork
import com.allient.folio.endlessPage
import com.allient.folio.home.BookCloth
import com.allient.folio.home.DESK_ASPECT
import com.allient.folio.home.DeskObject
import com.allient.folio.home.DeskShape
import com.allient.folio.home.NotebookCover
import com.allient.folio.home.NoteFolder
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.FileDown
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Upload
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import java.text.DateFormat
import java.util.Date

/** The sizes of text in the library; everything is set in Geist. */
@Composable
internal fun type(size: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) =
    TextStyle(fontFamily = folioFontFamily(), fontSize = size.sp, lineHeight = (size * 1.35f).sp, fontWeight = weight, letterSpacing = tracking.sp)

/** Shows where the keyboard is. A click leaves no ring behind. */
@Composable
internal fun Modifier.focusRing(source: InteractionSource, shape: Shape): Modifier {
    val focused by source.collectIsFocusedAsState()
    return if (focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard) border(2.dp, FolioColors.Sage, shape) else this
}

@Composable
internal fun Modifier.pressable(shape: Shape, role: Role = Role.Button, onClick: () -> Unit) = pressable(shape, role, remember { MutableInteractionSource() }, ripple(), onClick)

/** With [indication] null, a part of it shows the pointer by drawing [source] itself. */
@Composable
private fun Modifier.pressable(shape: Shape, role: Role, source: MutableInteractionSource, indication: Indication?, onClick: () -> Unit) =
    focusRing(source, shape).clip(shape).clickable(source, indication, role = role, onClick = onClick)

/** A round button with only an icon, smaller than [BarButton], for places with many of them. */
@Composable
internal fun SmallButton(icon: ImageVector, label: String, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.size(32.dp).pressable(CircleShape, onClick = onClick).testTag(tag).semantics { contentDescription = label }, Alignment.Center) { LucideGlyph(icon, Modifier.size(18.dp), FolioColors.Muted) }

/** What can be done with a note here. The tablet's notes are only read, so nothing changes them. */
internal class NoteActions(val open: () -> Unit, val pdf: (() -> Unit)?, val pdfPages: (() -> Unit)?, val showInFolder: (() -> Unit)?)

/** An infinite canvas has no cover. */
internal val Notebook.hasCover get() = !infiniteCanvas && NotebookCovers.choiceOf(this).isNotEmpty()

/** The cloth of a note's spine, as on the tablet: its folder's, else one of its own. */
internal fun OpenLibrary.clothOf(note: Notebook): Color = folders.firstOrNull { it.id == note.folderId }?.let { BookCloth.of(it.color) } ?: BookCloth.clothFor(note.id)

/** [note] as it lies on the tablet's shelf ([DeskObject]): closed under its cover, or open at its first page. All of them have one size. */
@Composable
private fun Cover(note: Notebook, cloth: Color, pictures: PagePictures, live: Boolean, modifier: Modifier, small: Boolean = false) {
    val shape = if (note.infiniteCanvas) DeskShape.Canvas else if (note.hasCover) DeskShape.Cover else DeskShape.Notebook
    DeskObject(shape, cloth, modifier.testTag("frame-${note.title}").aspectRatio(DESK_ASPECT), frame = if (live) FolioColors.Sage else null, small = small) {
        if (note.hasCover) return@DeskObject NotebookCover(NotebookCovers.choiceOf(note), Modifier.fillMaxSize().testTag("cover-${note.title}")) { path, area ->
            val own by produceState(pictures.coverReady(path)?.toComposeImageBitmap(), path) { if (value == null) value = pictures.cover(path)?.toComposeImageBitmap() }
            own?.let { Image(it, null, area, contentScale = ContentScale.Crop) }
        }
        val width = with(LocalDensity.current) { (if (small) 56.dp else 240.dp).roundToPx() }
        // Keyed by the page itself: it is another one after a change on the tablet.
        val image by produceState(pictures.thumbnailReady(note, width)?.toComposeImageBitmap(), note.pages.firstOrNull(), width, pictures) { value = pictures.thumbnail(note, width)?.toComposeImageBitmap() }
        // A wide page is whole, whatever that leaves free above and below.
        if (note.isWide) Box(Modifier.fillMaxSize().background(FolioColors.Tile), Alignment.Center) { image?.let { PagePicture(it, Modifier.fillMaxWidth().aspectRatio(1f / note.thumbnailRatio)) } }
        else image?.let { PagePicture(it, Modifier.fillMaxSize()) }
    }
}

@Composable
private fun PagePicture(image: ImageBitmap, modifier: Modifier) = Image(image, null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)

/** The date the notes are in order of. */
@Composable
private fun dateOf(note: Notebook, place: Place, sort: NoteSort): String {
    val time = when { place == Place.Recent -> note.openedAt; sort == NoteSort.Created -> note.createdAt; else -> note.updatedAt }
    return remember(time) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time)) }
}

@Composable
private fun FavoriteMark(note: Notebook) {
    if (!note.favorite) return
    val label = stringResource(Res.string.favorites)
    LucideGlyph(Lucide.Star, Modifier.padding(horizontal = 4.dp).size(15.dp).testTag("favorite-mark").semantics { contentDescription = label }, FolioColors.Sage, FolioColors.Sage)
}

/** Opens [NoteMenu] where a right click lands, or at the button. */
internal class MenuPlace { var open by mutableStateOf(false); var at by mutableStateOf<IntOffset?>(null) }

/** A place listens in the main [pass], after the things in it took what is theirs. */
internal fun Modifier.rightClick(menu: MenuPlace, pass: PointerEventPass = PointerEventPass.Initial) = pointerInput(menu) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(pass)
            if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed || event.changes.any { it.isConsumed }) continue
            menu.at = event.changes.first().position.round(); menu.open = true
            event.changes.forEach { it.consume() }
        }
    }
}

@Composable
internal fun MenuRow(menu: MenuPlace, label: String, icon: ImageVector?, tag: String, enabled: Boolean = true, act: () -> Unit) =
    DropdownMenuItem({ Text(label, style = type(14)) }, { menu.open = false; act() }, Modifier.testTag(tag), leadingIcon = { if (icon != null) LucideGlyph(icon, Modifier.size(18.dp), FolioColors.Muted) }, enabled = enabled)

@Composable
private fun NoteMenu(menu: MenuPlace, actions: NoteActions) {
    @Composable fun item(label: String, icon: ImageVector, tag: String, enabled: Boolean = true, act: () -> Unit) = MenuRow(menu, label, icon, tag, enabled, act)
    DropdownMenu(menu.open, { menu.open = false }) {
        item(stringResource(Res.string.note_open), Lucide.BookOpen, "menu-open", act = actions.open)
        // One PDF is made at a time.
        item(stringResource(Res.string.pdf_notebook), Lucide.FileDown, "menu-pdf", actions.pdf != null) { actions.pdf?.invoke() }
        actions.pdfPages?.let { item(stringResource(Res.string.pdf_pages), Lucide.ListChecks, "menu-pdf-pages", actions.pdf != null, it) }
        actions.showInFolder?.let { item(stringResource(Res.string.show_in_folder), Lucide.FolderOpen, "menu-show-in-folder", act = it) }
    }
}

@Composable
private fun OptionsButton(note: Notebook, menu: MenuPlace, actions: NoteActions) = Box {
    SmallButton(Lucide.EllipsisVertical, stringResource(Res.string.note_options, note.title), "options-${note.title}") { menu.at = null; menu.open = true }
    if (menu.at == null) NoteMenu(menu, actions)
}

@Composable
private fun BoxScope.RightClickMenu(menu: MenuPlace, actions: NoteActions) { menu.at?.let { at -> Box(Modifier.align(Alignment.TopStart).offset { at }) { NoteMenu(menu, actions) } } }

@Composable
internal fun NoteCard(note: Notebook, cloth: Color, pictures: PagePictures, live: Boolean, place: Place, sort: NoteSort, narrow: Boolean, actions: NoteActions, modifier: Modifier = Modifier) {
    val menu = remember { MenuPlace() }; val source = remember { MutableInteractionSource() }
    Box(modifier) {
        Column(Modifier.rightClick(menu).pressable(RoundedCornerShape(6.dp), Role.Button, source, null, actions.open).testTag("notebook-${note.title}")) {
            // Only the picture darkens under the pointer: a shade over the whole card would touch the title. Nothing cuts its shadow off.
            Box {
                Cover(note, cloth, pictures, live, Modifier.fillMaxWidth())
                Box(Modifier.matchParentSize().clip(if (note.infiniteCanvas) RoundedCornerShape(13) else RoundedCornerShape(4.dp)).indication(source, ripple()))
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                Text(note.title, Modifier.weight(1f).padding(vertical = 5.dp), style = type(15, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) { FavoriteMark(note); OptionsButton(note, menu, actions) }
            }
            if (live) Text(stringResource(Res.string.live), Modifier.testTag("live-mark"), style = type(13, FontWeight.Medium), color = FolioColors.Sage)
            Row(Modifier.padding(end = 8.dp, bottom = 4.dp)) {
                val size = if (note.endlessPage != null) stringResource(Res.string.endless_page) else if (note.infiniteCanvas) null else pluralStringResource(Res.plurals.pages, note.pages.size, note.pages.size)
                Column(Modifier.weight(1f)) {
                    Text(dateOf(note, place, sort), style = type(13), color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (narrow && size != null) Text(size, style = type(13), color = FolioColors.Muted, maxLines = 1)
                }
                if (!narrow && size != null) Text(size, Modifier.padding(start = 8.dp), style = type(13), color = FolioColors.Muted, maxLines = 1)
            }
        }
        RightClickMenu(menu, actions)
    }
}

@Composable
internal fun NoteRow(note: Notebook, cloth: Color, pictures: PagePictures, live: Boolean, place: Place, sort: NoteSort, narrow: Boolean, actions: NoteActions) {
    val menu = remember { MenuPlace() }
    val size = if (note.endlessPage != null) stringResource(Res.string.endless_page) else if (note.infiniteCanvas) stringResource(Res.string.infinite_canvas) else pluralStringResource(Res.plurals.pages, note.pages.size, note.pages.size)
    Box {
        Row(Modifier.fillMaxWidth().rightClick(menu).pressable(RoundedCornerShape(8.dp), onClick = actions.open).testTag("notebook-${note.title}").padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(56.dp), Alignment.Center) { Cover(note, cloth, pictures, live, Modifier.width(40.dp), small = true) }
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(note.title, style = type(15, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (live) Text(stringResource(Res.string.live), Modifier.testTag("live-mark"), style = type(13, FontWeight.Medium), color = FolioColors.Sage)
                else if (narrow) Text(dateOf(note, place, sort), style = type(13), color = FolioColors.Muted, maxLines = 1)
            }
            FavoriteMark(note)
            if (!narrow) {
                Text(size, Modifier.padding(start = 12.dp).width(130.dp), style = type(13), color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dateOf(note, place, sort), Modifier.width(110.dp), style = type(13), color = FolioColors.Muted, maxLines = 1)
            }
            OptionsButton(note, menu, actions)
        }
        RightClickMenu(menu, actions)
    }
}

@Composable
internal fun FolderCard(folder: NoteFolder, held: Int, modifier: Modifier = Modifier, onUpload: () -> Unit, onClick: () -> Unit) = Box(modifier) {
    val shape = RoundedCornerShape(10.dp); val menu = remember { MenuPlace() }
    Row(Modifier.fillMaxWidth().rightClick(menu).pressable(shape, onClick = onClick).background(FolioColors.Surface).border(1.dp, FolioColors.Hairline, shape).testTag("folder-card-${folder.name}").padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        FolderArtwork(folder.color, folder.style, Modifier.size(46.dp, 40.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(folder.name, style = type(15, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pluralStringResource(Res.plurals.items, held, held), style = type(13), color = FolioColors.Muted, maxLines = 1)
        }
    }
    menu.at?.let { at -> Box(Modifier.offset { at }) { DropdownMenu(menu.open, { menu.open = false }) {
        MenuRow(menu, stringResource(Res.string.note_open), Lucide.FolderOpen, "menu-open", act = onClick)
        MenuRow(menu, stringResource(Res.string.upload_here), Lucide.Upload, "menu-upload", act = onUpload)
    } } }
}
