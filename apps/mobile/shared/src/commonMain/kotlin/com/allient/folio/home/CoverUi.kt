package com.allient.folio.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioBrand
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.NotebookCovers
import com.allient.folio.drawBookFold
import com.allient.folio.templateCategoryName
import com.allient.folio.coverCloth
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Draws the picture file at a path, filling the area; the host reads it off the main thread. */
typealias CoverPicture = @Composable (path: String, modifier: Modifier) -> Unit

/**
 * The pictures the person added as covers, when the host can keep them. [items] are files, newest first; [onAdd] gets
 * "camera" or "gallery" and the host reports the result by changing [items].
 */
class OwnCovers(val items: List<String>, val onAdd: (source: String) -> Unit, val onDelete: (String) -> Unit) {
    companion object {
        private fun name(path: String) = path.substringAfterLast('/')

        /** Whether [choice] is [item] or a note's own copy of it, which keeps the name before a "~". */
        fun isChosen(choice: String, item: String): Boolean = NotebookCovers.ownImage(choice)?.let { it == item || name(it).startsWith(name(item).substringBeforeLast('.') + "~") } == true
    }
}

internal val BookShape = RoundedCornerShape(topStartPercent = 3, bottomStartPercent = 3, topEndPercent = 7, bottomEndPercent = 7)

/** All corners alike: a shadow of [BookShape] itself is much slower to draw. */
private val ShadowShape = RoundedCornerShape(5)

/** The cover [choice] ([NotebookCovers]) as a book, as large as fits in the middle of the area. */
@Composable
fun NotebookCover(choice: String, modifier: Modifier = Modifier, picture: CoverPicture? = null) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(1f / NotebookCovers.SHAPE).shadow(3.dp, ShadowShape, clip = false)) {
            val own = NotebookCovers.ownImage(choice)
            if (own != null) Box(Modifier.matchParentSize().clip(BookShape)) {
                // The cloth shows while the picture is being read, and stays when its file is gone.
                Box(Modifier.matchParentSize().background(coverCloth("sage")))
                picture?.invoke(own, Modifier.matchParentSize())
                Canvas(Modifier.matchParentSize()) { drawBookFold() }
            } else DrawnCover(choice, Modifier.matchParentSize())
        }
    }
}

/** A cover of Folio's own from [CoverPictures]; its plain colour shows for the moment it is being painted. */
@Composable
private fun DrawnCover(cover: String, modifier: Modifier) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var painted by remember(cover, size) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(cover, size) { if (size.width > 0 && size.height > 0) painted = CoverPictures.paint(cover, size) }
    Canvas(modifier.onSizeChanged { size = it }) {
        (painted ?: CoverPictures.ready(cover, IntSize(this.size.width.toInt(), this.size.height.toInt())))?.let { drawImage(it) } ?: drawRoundRect(if (NotebookCovers.artOf(cover) == null) coverCloth(cover) else HomeLine, cornerRadius = CornerRadius(this.size.width * .05f))
    }
}

/** The shelves named as the paper templates' ones. */
private val FieldShelves = setOf("learn", "planner", "write", "work", "medical", "design", "code", "architecture", "teaching", "science", "music")

@Composable
internal fun coverShelfName(shelf: String): String = if (shelf in FieldShelves) templateCategoryName(shelf.replaceFirstChar { it.uppercase() }) else stringResource(when (shelf) {
    "own" -> Res.string.cover_shelf_own
    "general" -> Res.string.cover_shelf_general
    "colour" -> Res.string.cover_shelf_colour
    "food" -> Res.string.cover_shelf_food
    "nature" -> Res.string.cover_shelf_nature
    "art" -> Res.string.cover_shelf_art
    else -> Res.string.cover_shelf_illustration
})

/** The shelves the sheet and the dialog show: without a place to keep pictures there is no own one. */
internal fun coverShelves(own: OwnCovers?, profession: String = ""): List<String> = NotebookCovers.shelves(profession).filter { it != "own" || own != null }

/** The row of shelves. */
@Composable
internal fun CoverTabs(shelf: String, own: OwnCovers?, profession: String, onShelf: (String) -> Unit) =
    SheetTabs(coverShelves(own, profession).map { it to coverShelfName(it) }, shelf, onShelf, "cover-tab")

/** The tiles of [shelf]: **No cover** first, then the covers; the own shelf starts with the tile that adds one. */
internal fun LazyGridScope.coverTiles(shelf: String, choice: String, own: OwnCovers?, picture: CoverPicture?, onPick: (String) -> Unit, onDelete: (String) -> Unit) {
    if (shelf == "own" && own != null) item(key = "cover-add") { AddOwnTemplateTile(NotebookCovers.SHAPE, "cover-own", withPdf = false, tile = { label, open -> DashedCover(label, "cover-own-add", Symbol.Plus, false, open) }, onAdd = own.onAdd) }
    item(key = "cover-none") {
        DashedCover(stringResource(Res.string.cover_none), "cover-none", if (choice.isEmpty()) Symbol.Check else null, choice.isEmpty()) { onPick("") }
    }
    if (shelf == "own") items(own?.items.orEmpty(), key = { it }) { path ->
        val name = stringResource(Res.string.cover_own_name, own!!.items.size - own.items.indexOf(path))
        CoverTile(OwnCovers.isChosen(choice, path), name, "cover-own-${own.items.indexOf(path)}", { onPick(NotebookCovers.OWN + path) }) {
            NotebookCover(NotebookCovers.OWN + path, Modifier.matchParentSize(), picture)
            val delete = stringResource(Res.string.custom_template_delete_named, name)
            IconButton({ onDelete(path) }, Modifier.align(Alignment.TopEnd).size(48.dp).testTag("cover-delete-${own.items.indexOf(path)}").semantics { contentDescription = delete }) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(FolioColors.Surface.copy(alpha = .9f)).border(1.dp, FolioBrand.Hairline, CircleShape), contentAlignment = Alignment.Center) {
                    HomeSymbol(Symbol.Trash, Modifier.size(18.dp), tint = HomeInk)
                }
            }
        }
    } else itemsIndexed(NotebookCovers.onShelf(shelf), key = { _, id -> id }) { index, id ->
        val name = stringResource(Res.string.cover_name, coverShelfName(shelf), index + 1)
        CoverTile(choice == id, name, "cover-$id", { onPick(id) }) { NotebookCover(id, Modifier.matchParentSize(), picture) }
    }
}

/** A tile that is no book: a dashed outline with its name inside and, under it, a plus or the tick of the chosen one. */
@Composable
private fun DashedCover(label: String, tag: String, icon: Symbol?, chosen: Boolean, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val line = if (chosen) primary else HomeLine
    Column(Modifier.padding(6.dp).fillMaxWidth().aspectRatio(1f / NotebookCovers.SHAPE).clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).testTag(tag)
        .semantics(mergeDescendants = true) { contentDescription = label; selected = chosen }
        .drawBehind {
            val width = (if (chosen) 2.dp else 1.5.dp).toPx()
            drawRoundRect(line, androidx.compose.ui.geometry.Offset(width / 2, width / 2), androidx.compose.ui.geometry.Size(size.width - width, size.height - width), CornerRadius(6.dp.toPx()),
                Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
        }.padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(label, fontSize = 13.sp, lineHeight = 17.sp, color = if (chosen) HomeInk else HomeMuted, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        // The room of the icon is kept, so the name does not move when the tile is chosen.
        Box(Modifier.padding(top = 10.dp).size(24.dp).then(if (icon == null) Modifier else Modifier.clip(CircleShape).background(primary)), contentAlignment = Alignment.Center) {
            icon?.let { HomeSymbol(it, Modifier.size(15.dp), tint = FolioColors.OnAccent) }
        }
    }
}

/** One book in the grid; the chosen one has an outline and a tick. */
@Composable
private fun CoverTile(chosen: Boolean, name: String, tag: String, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val source = remember { MutableInteractionSource() }
    val highlight = rememberTileHighlight(source)
    Column(Modifier.clickable(interactionSource = source, indication = null, onClick = onClick).testTag(tag).semantics { contentDescription = name; selected = chosen }) {
        val frame = RoundedCornerShape(10.dp)
        Box(Modifier.fillMaxWidth().then(if (chosen || highlight.focused) Modifier.border(2.dp, if (chosen) primary else primary.copy(alpha = .6f), frame) else Modifier).padding(6.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f / NotebookCovers.SHAPE)) { content(); TileTint(highlight) }
            if (chosen) Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(24.dp).clip(CircleShape).background(primary), contentAlignment = Alignment.Center) {
                HomeSymbol(Symbol.Check, Modifier.size(15.dp), tint = FolioColors.OnAccent)
            }
        }
    }
}

/** "Delete this cover?": notebooks that use it have their own copy. */
@Composable
internal fun DeleteOwnCoverDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.cover_delete_title)) }, text = { Text(stringResource(Res.string.cover_delete_detail)) },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirm-delete-cover")) { Text(stringResource(Res.string.home_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.custom_template_cancel)) } })
}

/** Runs [onNew] for a picture that joins [own], so that a cover just added is the one chosen. */
@Composable
internal fun ChooseNewCover(own: OwnCovers?, onNew: (String) -> Unit) {
    val current by rememberUpdatedState(onNew)
    var known by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(own?.items) {
        val items = own?.items ?: return@LaunchedEffect
        val before = known
        known = items.toSet()
        // More than one at once is the list being read for the first time.
        if (before != null) items.filter { it !in before }.singleOrNull()?.let { current(NotebookCovers.OWN + it) }
    }
}

/** Chooses the cover of a notebook that exists: the shelves, and **Done** to keep what is chosen. */
@Composable
internal fun CoverDialog(title: String, initial: String, own: OwnCovers?, picture: CoverPicture?, profession: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var choice by rememberSaveable { mutableStateOf(initial) }
    var shelf by rememberSaveable { mutableStateOf(NotebookCovers.shelves.firstOrNull { initial.isNotEmpty() && initial in NotebookCovers.onShelf(it) } ?: if (own != null && NotebookCovers.ownImage(initial) != null) "own" else "general") }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    ChooseNewCover(own) { choice = it }
    deleting?.let { path -> DeleteOwnCoverDialog({ if (OwnCovers.isChosen(choice, path) && choice != initial) choice = initial; own?.onDelete(path); deleting = null }, { deleting = null }) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.fillMaxWidth(.94f).widthIn(max = 680.dp).fillMaxHeight(.88f).testTag("cover-dialog")) {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    HomeIconButton(Symbol.Close, stringResource(Res.string.custom_template_cancel), false, onDismiss, tag = "cover-close")
                    Text(title, Modifier.weight(1f).padding(horizontal = 4.dp), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Button(onClick = { onDone(choice) }, modifier = Modifier.height(48.dp).testTag("cover-done"), shape = RoundedCornerShape(24.dp)) { Text(stringResource(Res.string.paper_colour_done)) }
                }
                CoverTabs(shelf, own, profession) { shelf = it }
                Spacer(Modifier.height(12.dp))
                BoxWithConstraints { TemplateGrid(maxWidth >= 560.dp) { coverTiles(shelf, choice, own, picture, { choice = it }) { deleting = it } } }
            }
        }
    }
}

/** One of the two books on top of the New note sheet, the cover and the paper: what is shown below belongs to the chosen one. */
@Composable
internal fun SideTile(label: String, on: Boolean, tag: String, description: String, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.width(88.dp).clip(shape).background(if (on) primary.copy(alpha = .12f) else androidx.compose.ui.graphics.Color.Transparent)
        .border(if (on) 1.5.dp else 1.dp, if (on) primary else FolioBrand.Hairline, shape).clickable(onClick = onClick).testTag(tag)
        .semantics { selected = on; contentDescription = description }.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(98.dp), contentAlignment = Alignment.Center, content = content)
        Text(label, Modifier.padding(top = 4.dp), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, color = if (on) primary else HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What the cover tile shows while there is none: a dashed book with a plus. */
@Composable
internal fun NoCoverYet(modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(1f / NotebookCovers.SHAPE), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) { drawRoundRect(HomeLine, cornerRadius = CornerRadius(5.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))) }
            HomeSymbol(Symbol.Plus, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}
