package com.allient.folio

import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What the iPad's object menus do to the page: the same fields and limits as Android's selection bar and panels. */

private fun IosLibrary.editText(noteId: String, pageId: String, id: String, change: (InkText) -> InkText) =
    editPage(noteId, pageId) { page -> page.copy(texts = page.texts.map { if (it.id == id) change(it) else it }) }

private fun IosLibrary.editBlock(noteId: String, pageId: String, id: String, change: (InkBlock) -> InkBlock) =
    editPage(noteId, pageId) { page -> page.copy(blocks = page.blocks.map { if (it.id == id) change(it) else it }) }

fun IosLibrary.styleText(noteId: String, pageId: String, id: String, size: Float, color: Int, bold: Boolean, italic: Boolean,
                         underline: Boolean, alignment: String, lineSpacing: Float) = editText(noteId, pageId, id) {
    it.copy(size = size.coerceIn(8f, maxOf(96f, it.size)), color = color, bold = bold, italic = italic, underline = underline, alignment = alignment,
        lineSpacing = lineSpacing.coerceIn(.7f, 2f))
}

/** A sticky or code note: paper colour, text size and ink; an ink of 0 is the default. */
fun IosLibrary.styleNote(noteId: String, pageId: String, id: String, fill: Int, textSize: Float, textColor: Int, code: Boolean) =
    editBlock(noteId, pageId, id) { it.copy(fill = fill, textSize = textSize.coerceIn(6f, 96f), textColor = textColor, code = code) }

fun IosLibrary.styleTable(noteId: String, pageId: String, id: String, rows: Int, columns: Int, headerRow: Boolean, headerColumn: Boolean,
                          borderWidth: Float, borderColor: Int, fill: Int) = editBlock(noteId, pageId, id) {
    it.copy(rows = resizeFractions(it.rows, rows), columns = resizeFractions(it.columns, columns), headerRow = headerRow, headerColumn = headerColumn,
        borderWidth = borderWidth.coerceIn(0f, 8f), borderColor = borderColor, fill = fill)
}

/** One of Android's table actions on the cells from ([row], [column]) to ([lastRow], [lastColumn]). */
fun IosLibrary.changeCells(noteId: String, pageId: String, id: String, action: String, row: Int, column: Int, lastRow: Int, lastColumn: Int) =
    editBlock(noteId, pageId, id) { block ->
        when (action) {
            "row-above" -> block.insertRow(row)
            "row-below" -> block.insertRow(lastRow + 1)
            "column-left" -> block.insertColumn(column)
            "column-right" -> block.insertColumn(lastColumn + 1)
            "delete-row" -> (lastRow downTo row).fold(block) { next, at -> next.deleteRow(at) }
            "delete-column" -> (lastColumn downTo column).fold(block) { next, at -> next.deleteColumn(at) }
            "merge" -> block.mergeRange(listOf(row, column, lastRow, lastColumn))
            "unmerge" -> block.unmerge(row, column)
            "equalize" -> block.copy(rows = equalFractions(block.rows.size), columns = equalFractions(block.columns.size))
            else -> block
        }
    }

/** A drawn shape's line and fill. As on Android something always shows: with no border the fill is on. */
fun IosLibrary.styleShape(noteId: String, pageId: String, id: String, color: Int, width: Float, lineStyle: String, border: Boolean, filled: Boolean, fillColor: Int) =
    editPage(noteId, pageId) { page ->
        page.copy(strokes = page.strokes.map {
            if (it.id != id) it else it.copy(color = if (border) color or 0xFF000000.toInt() else color and 0xFFFFFF, width = width.coerceIn(.5f, 40f),
                lineStyle = lineStyle, filled = filled || !border, fillColor = if (filled || !border) fillColor else null)
        })
    }

/** Turns objects by [degrees], each about its own middle; pen strokes turn together, as one drawing. A note or a table does not turn, as on Android. */
fun IosLibrary.turn(noteId: String, pageId: String, ids: List<String>, degrees: Float) {
    val chosen = ids.toSet()
    val height = 600f / pageAspect(noteId)
    val angle = degrees * PI.toFloat() / 180f
    editLinked(noteId, pageId, chosen) { page ->
        page.copy(texts = page.texts.map { if (it.id in chosen && it.kind == "plain") it.copy(rotation = (it.rotation + degrees).mod(360f)) else it },
            images = page.images.map { if (it.id in chosen) it.copy(rotation = (it.rotation + degrees).mod(360f)) else it },
            strokes = page.inkMiddle(chosen).let { middle -> page.strokes.map { if (it.id in chosen) it.mapped(height, middle) { x, y -> x * cos(angle) - y * sin(angle) to x * sin(angle) + y * cos(angle) } else it } })
    }
}

/** Mirrors objects sideways, or up and down when [vertical]. */
fun IosLibrary.mirror(noteId: String, pageId: String, ids: List<String>, vertical: Boolean) {
    val chosen = ids.toSet()
    editLinked(noteId, pageId, chosen) { page ->
        page.copy(texts = page.texts.map { if (it.id !in chosen || it.kind != "plain") it else if (vertical) it.copy(flipY = !it.flipY) else it.copy(flipX = !it.flipX) },
            images = page.images.map { if (it.id !in chosen) it else if (vertical) it.copy(flipY = !it.flipY) else it.copy(flipX = !it.flipX) },
            strokes = page.inkMiddle(chosen).let { middle -> page.strokes.map { if (it.id in chosen) it.mapped(1f, middle) { x, y -> if (vertical) x to -y else -x to y } else it } })
    }
}

/** The middle of the chosen pen strokes together; null without any. */
private fun NotebookPage.inkMiddle(chosen: Set<String>): Pair<Float, Float>? = strokes.filter { it.id in chosen && !isDrawnShape(it) && it.points.isNotEmpty() }.let { ink ->
    if (ink.isEmpty()) null else (ink.minOf { it.bounds.left } + ink.maxOf { it.bounds.right }) / 2 to (ink.minOf { it.bounds.top } + ink.maxOf { it.bounds.bottom }) / 2
}

/** The stroke with its points moved about its middle, or about [middle] for pen ink, in page units: 600 across and [height] down. */
private fun InkStroke.mapped(height: Float, middle: Pair<Float, Float>?, move: (Float, Float) -> Pair<Float, Float>): InkStroke {
    val own = (bounds.left + bounds.right) / 2 to (bounds.top + bounds.bottom) / 2
    val (x, y) = if (middle == null || isDrawnShape(this)) own else middle
    return copy(points = points.map { point ->
        val (dx, dy) = move((point.x - x) * 600f, (point.y - y) * height)
        point.copy(x = x + dx / 600f, y = y + dy / height)
    })
}

/** Stretches a picture, note, table or shape so that its box ends [dx], [dy] further on, in page fractions. */
fun IosLibrary.stretch(noteId: String, pageId: String, id: String, dx: Float, dy: Float) = editLinked(noteId, pageId, setOf(id)) { page ->
    fun wide(value: Float) = (value + dx).coerceAtLeast(.03f)
    fun high(value: Float) = (value + dy).coerceAtLeast(.02f)
    page.copy(
        images = page.images.map { image ->
            // A picture keeps its proportions, as with Android's corner handles.
            if (image.id != id) image else maxOf(wide(image.width) / image.width, .05f).let { image.copy(width = image.width * it, height = image.height * it) }
        },
        blocks = page.blocks.map { if (it.id == id) it.copy(width = wide(it.width), height = high(it.height)) else it },
        texts = page.texts.map { text -> if (text.id == id) text.copy(size = (text.size * (1 + dx * 2)).coerceIn(8f, maxOf(400f, text.size)), boxWidth = wide(text.boxWidth)) else text },
        strokes = page.strokes.map { stroke ->
            if (stroke.id != id) stroke else {
                val box = stroke.bounds
                val across = if (box.right - box.left < .001f) 1f else wide(box.right - box.left) / (box.right - box.left)
                val down = if (box.bottom - box.top < .001f) 1f else high(box.bottom - box.top) / (box.bottom - box.top)
                stroke.copy(points = stroke.points.map { it.copy(x = box.left + (it.x - box.left) * across, y = box.top + (it.y - box.top) * down) })
            }
        })
}

/** [move] is one of [PageOrder.Move]; a shape only goes to the front or the back of the ink. */
fun IosLibrary.reorder(noteId: String, pageId: String, id: String, move: String) = editPage(noteId, pageId) { page ->
    val step = PageOrder.Move.valueOf(move)
    val stroke = page.strokes.firstOrNull { it.id == id }
    if (stroke == null) PageOrder.reorder(page, id, step)
    else (page.strokes - stroke).let { rest -> page.copy(strokes = if (step == PageOrder.Move.Front || step == PageOrder.Move.Forward) rest + stroke else listOf(stroke) + rest) }
}

fun IosLibrary.moveToLayer(noteId: String, pageId: String, ids: List<String>, layerId: String) {
    val chosen = ids.toSet()
    editPage(noteId, pageId) { page ->
        page.copy(texts = page.texts.map { if (it.id in chosen) it.copy(layerId = layerId) else it }, images = page.images.map { if (it.id in chosen) it.copy(layerId = layerId) else it },
            blocks = page.blocks.map { if (it.id in chosen) it.copy(layerId = layerId) else it }, strokes = page.strokes.map { if (it.id in chosen) it.copy(layerId = layerId) else it })
    }
}

/** What was copied or cut, shared by every note until the app closes. */
private var clipboard = ObjectClipboard()

fun IosLibrary.clipObjects(noteId: String, pageId: String, ids: List<String>) {
    clipboard = picked(noteId, pageId, ids)
}

private fun IosLibrary.picked(noteId: String, pageId: String, ids: List<String>): ObjectClipboard {
    val chosen = ids.toSet()
    val page = pageOf(noteId, pageId) ?: return ObjectClipboard()
    return ObjectClipboard(page.images.filter { it.id in chosen }, page.texts.filter { it.id in chosen }, page.strokes.filter { it.id in chosen }, page.blocks.filter { it.id in chosen })
}

val IosLibrary.canPaste: Boolean get() = !clipboard.isEmpty()

/** Pastes on the active layer, over what is there, and returns the new objects' ids. */
fun IosLibrary.pasteObjects(noteId: String, pageId: String): List<String> = paste(noteId, pageId, clipboard)

/** A copy beside the original; what was copied before stays on the clipboard. */
fun IosLibrary.duplicateObjects(noteId: String, pageId: String, ids: List<String>): List<String> = paste(noteId, pageId, picked(noteId, pageId, ids))

private fun IosLibrary.paste(noteId: String, pageId: String, objects: ObjectClipboard): List<String> {
    val note = notebook(noteId) ?: return emptyList()
    val page = pageOf(noteId, pageId) ?: return emptyList()
    val layer = activeLayerId(pageId, page)
    val z = (PageOrder.objects(page, layer).maxOfOrNull { PageOrder.z(it) } ?: 0f) + 1f
    val added = objects.pasted(layer, z, note.infiniteCanvas)
    editPage(noteId, pageId) {
        it.copy(images = it.images + added.images, texts = it.texts + added.texts, strokes = it.strokes + added.strokes, blocks = it.blocks + added.blocks)
    }
    return added.images.map { it.id } + added.texts.map { it.id } + added.strokes.map { it.id } + added.blocks.map { it.id }
}

/** Above the ink, so a version that draws a cover as a plain box still hides the writing under it. */
internal fun NotebookPage.withCover(x: Float, y: Float, width: Float, height: Float): NotebookPage {
    val fill = 0xFF6F9F92.toInt()
    val z = maxOf(PageOrder.INK, blocks.maxOfOrNull { it.z } ?: 0f) + 1f
    return copy(blocks = blocks + InkBlock(kind = InkBlock.Cover, x = x, y = y, width = width.coerceAtLeast(StudyCovers.MIN_SIDE), height = height.coerceAtLeast(StudyCovers.MIN_SIDE),
        fill = fill, headerRow = false, headerColumn = false, borderColor = fill, z = z))
}

/** Hides an object's box, in page fractions, under a study cover: a flashcard. */
fun IosLibrary.coverBox(noteId: String, pageId: String, x: Float, y: Float, width: Float, height: Float) =
    editPage(noteId, pageId) { it.withCover(x, y, width, height) }

/** A card on the page as Android writes it: "link-note", "link-web", "link-file" or "timestamp", and what it opens. */
fun IosLibrary.addCard(noteId: String, pageId: String, kind: String, text: String, target: String) = editPage(noteId, pageId) { page ->
    val index = page.texts.count { it.kind != "plain" }
    page.copy(texts = page.texts + InkText(text = text, x = .10f + (index % 2) * .45f, y = (.13f + (index / 2) * .09f).coerceAtMost(.86f), kind = kind, target = target,
        boxWidth = if (kind == "timestamp") .45f else .32f))
}

fun IosLibrary.updateCard(noteId: String, pageId: String, id: String, text: String, target: String) =
    editText(noteId, pageId, id) { it.copy(text = text, target = target) }

/** Copies a file into the library's media and lists it with the notebook's attachments; its id, or "" when it could not be read. */
fun IosLibrary.addAttachment(noteId: String, source: String, name: String, mimeType: String): String {
    val path = try {
        val directory = documentsPath("media")
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        // The name in the path is ours: the picked one could hold anything.
        val suffix = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(8)
        "$directory/${newId()}${if (suffix.isEmpty()) "" else ".$suffix"}".also { FileSystem.SYSTEM.copy(source.toPath(), it.toPath()) }
    } catch (_: okio.IOException) {
        return ""
    }
    val added = NoteAttachment(name = name, path = path, mimeType = mimeType)
    editNote(noteId) { it.copy(attachments = it.attachments + added) }
    return added.id
}

/** Takes what the pen wrote, typed text and pictures off the page: of [layerId] only, or of every layer that can be edited when it is empty. */
fun IosLibrary.clearPage(noteId: String, pageId: String, layerId: String) = editPage(noteId, pageId) { page ->
    val fixed = page.hiddenLayers() + page.lockedLayers()
    fun goes(layer: String) = if (layerId.isEmpty()) layer !in fixed else layer == layerId
    page.copy(strokes = page.strokes.filterNot { goes(it.layerId) }, texts = page.texts.filterNot { goes(it.layerId) }, images = page.images.filterNot { goes(it.layerId) })
}

/** A new page of [template] paper [where] ("before", "after" or "last") the page; the new page's place. */
fun IosLibrary.addPageLike(noteId: String, pageId: String, template: String, where: String): Int {
    val page = pageOf(noteId, pageId) ?: return 0
    return insert(noteId, pageId, where, NotebookPage(template = template, paperColor = page.paperColor))
}

/** Copies the first page of another notebook in; the new page's place. */
fun IosLibrary.addPageFrom(noteId: String, pageId: String, source: String, where: String): Int {
    val first = notebook(source)?.pages?.firstOrNull() ?: return 0
    return insert(noteId, pageId, where, first.copy(id = newId(), day = 0))
}

private fun IosLibrary.insert(noteId: String, pageId: String, where: String, page: NotebookPage): Int {
    val pages = notebook(noteId)?.pages ?: return 0
    val at = pages.indexOfFirst { it.id == pageId }.coerceAtLeast(0)
    val to = when (where) { "before" -> at; "last" -> pages.size; else -> at + 1 }
    editNote(noteId) { it.withPageInserted(to, page) }
    return to
}

/** The layer new ink goes on. */
fun IosLibrary.activeLayer(noteId: String, pageId: String): String = pageOf(noteId, pageId)?.let { activeLayerId(pageId, it) } ?: "ink"
