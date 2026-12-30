package com.allient.folio

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Which panel for joined shapes is open, as "next|shape id|side", "style|connector id" or "words|id"; survives rotation. */
@Composable
internal fun rememberConnectSheet() = rememberSaveable { mutableStateOf<String?>(null) }

internal fun InkCanvasView.connectTo(sheet: MutableState<String?>) { connect.onNext = { id, side -> sheet.value = "next|$id|${side.name}" } }

/** Opens the panel for a selection bar action about the one selected stroke. */
internal fun openConnectSheet(sheet: MutableState<String?>, action: CanvasAction, selected: Set<String>) {
    selected.singleOrNull()?.let { sheet.value = (if (action == CanvasAction.Connector) "style|" else "words|") + it }
}

@Composable
internal fun ConnectSheets(sheet: MutableState<String?>, page: NotebookPage, canvas: () -> InkCanvasView?, onMessage: (String) -> Unit, onPickFromPage: ((Int) -> Unit) -> Unit) {
    val parts = sheet.value?.split('|') ?: return
    val stroke = page.strokes.firstOrNull { it.id == parts.getOrNull(1) }
    val close = { sheet.value = null }
    // The shape went away (another edit, an undo): there is nothing to work on.
    if (stroke == null) { LaunchedEffect(parts) { close() }; return }
    when (parts[0]) {
        "next" -> {
            val noRoom = stringResource(R.string.connect_no_room)
            NextShapeSheet(stroke, close) { kind ->
                val added = canvas()?.connect?.addNext(stroke.id, ShapeSide.valueOf(parts[2]), kind, "") == true
                close(); if (!added) onMessage(noRoom)
            }
        }
        "style" -> ShapeConnections.style(stroke)?.let { ConnectorSheet(stroke, it, canvas, close, onPickFromPage) }
        else -> WordsSheet(stroke, canvas, close)
    }
}

private val NEXT_SHAPES = listOf(ShapeKind.Rectangle to R.string.connect_step, ShapeKind.Diamond to R.string.connect_decision,
    ShapeKind.Capsule to R.string.connect_end, ShapeKind.Document to R.string.tools_shape_document)

/** Only shapes an arrow can hold: no lines, axes or braces. */
private val HOLDABLE by lazy {
    val open = setOf(ShapeKind.PredefinedProcess, ShapeKind.InternalStorage, ShapeKind.SummingJunction, ShapeKind.OrJunction)
    ShapeLibrary.groups.filter { it.first in setOf("Basic", "Flowchart", "Arrows & callouts", "3D & math") }
        .map { (title, kinds) -> title to kinds.filter { it.closed || it in open } }
}

/** The shapes an arrow can hold whose name in the app's language, or in [english], has the words of [query]. */
internal fun searchShapes(query: String, resources: android.content.res.Resources, english: android.content.res.Resources): List<ShapeKind> {
    val roles = NEXT_SHAPES.toMap()
    return HOLDABLE.flatMap { it.second }.distinct().filter { kind ->
        matchesAll(query, listOfNotNull(kind.labelRes, roles[kind]).flatMap { listOf(resources.getString(it), english.getString(it)) })
    }
}

/** What comes next: a tap on a shape adds it joined. The search looks through every shape's name, in the app's language and in English. */
@Composable
private fun NextShapeSheet(source: InkStroke, onDismiss: () -> Unit, onPick: (ShapeKind?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var more by rememberSaveable { mutableStateOf(false) }
    ToolDialog(stringResource(R.string.connect_next_title), onDismiss, tag = "What comes next") {
        SearchField(query, { query = it }, stringResource(R.string.connect_search), "connect-search")
        if (query.isNotBlank()) {
            val resources = androidx.compose.ui.platform.LocalResources.current; val english = rememberEnglishResources()
            val found = remember(query, resources) { searchShapes(query, resources, english) }
            if (found.isEmpty()) Text(stringResource(R.string.search_no_results, query.trim()), Modifier.fillMaxWidth().testTag("connect-no-results"), fontSize = 13.sp, color = ChromeMuted, textAlign = TextAlign.Center)
            else ShapeGrid(found, null) { onPick(it) }
            return@ToolDialog
        }
        // Two rows of three: five in a row cut the longer names on a phone.
        val tile: @Composable RowScope.(Pair<ShapeKind, Int>) -> Unit = { (kind, label) ->
            NextTile(stringResource(label), kind.name.lowercase(), Modifier.weight(1f), { onPick(kind) }) { outline(shapeOutline(kind, size), 1.8.dp.toPx(), tips = false) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NextTile(stringResource(R.string.connect_same), "same", Modifier.weight(1f), { onPick(null) }) {
                val b = source.bounds
                val wide = (b.right - b.left).coerceAtLeast(.0001f); val tall = (b.bottom - b.top).coerceAtLeast(.0001f)
                outline(source.points.map { Offset(.08f + .84f * (it.x - b.left) / wide, .1f + .8f * (it.y - b.top) / tall) to it.pressure }, 1.8.dp.toPx(), tips = false)
            }
            NEXT_SHAPES.take(2).forEach { tile(it) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NEXT_SHAPES.drop(2).forEach { tile(it) }
            NextTile(stringResource(if (more) R.string.connect_fewer_shapes else R.string.connect_more_shapes), "more", Modifier.weight(1f), { more = !more }) {
                for (i in -1..1) drawCircle(ChromeInk, 2.4.dp.toPx(), Offset(size.width / 2f + i * 10.dp.toPx(), size.height / 2f))
            }
        }
        if (more) {
            ShapeChoices(null, HOLDABLE) { onPick(it) }
        }
    }
}

private fun shapeOutline(kind: ShapeKind, size: androidx.compose.ui.geometry.Size) =
    centredShape(kind, androidx.compose.ui.geometry.Rect(size.width * .08f, size.height * .1f, size.width * .92f, size.height * .9f), size.width, size.height).map { Offset(it.x, it.y) to it.pressure }

@Composable
private fun NextTile(label: String, tag: String, modifier: Modifier, onClick: () -> Unit, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    Surface(onClick, modifier.testTag("next-$tag").semantics(mergeDescendants = true) { }, shape = RoundedCornerShape(12.dp), color = FolioColors.SurfaceRaised, border = BorderStroke(1.dp, ChromeLine)) {
        Column(Modifier.heightIn(min = 76.dp).padding(horizontal = 4.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.size(44.dp, 28.dp), draw)
            Text(label, fontSize = 11.sp, lineHeight = 13.sp, color = ChromeInk, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Coded points (fractions of the canvas) as the page draws them: edges, and with [tips] an arrow's filled tips (a solid's silhouette only marks what its fill covers). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.outline(points: List<Pair<Offset, Float>>, thickness: Float, tips: Boolean = true) {
    val edges = Path(); val solid = points.filter { it.second == SolidPen.SILHOUETTE }.map { it.first }
    points.zipWithNext { (from, before), (to, code) ->
        if (code != SolidPen.LIFT && code != SolidPen.SILHOUETTE && before != SolidPen.SILHOUETTE) { edges.moveTo(from.x * size.width, from.y * size.height); edges.lineTo(to.x * size.width, to.y * size.height) }
    }
    drawPath(edges, ChromeInk, style = Stroke(thickness, cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (tips && solid.size > 2) drawPath(Path().apply { solid.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * size.width, p.y * size.height) else lineTo(p.x * size.width, p.y * size.height) }; close() }, ChromeInk)
}

@Composable
private fun Choice(label: String, tag: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    Surface(onClick, modifier.height(48.dp).testTag(tag).semantics(mergeDescendants = true) { contentDescription = label; selected = chosen }, shape = RoundedCornerShape(10.dp),
        color = if (chosen) FolioColors.AccentSoft else FolioColors.SurfaceRaised, border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) FolioColors.SageStrong else ChromeLine)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Canvas(Modifier.size(34.dp, 24.dp), draw) }
    }
}

/** A small connector drawn by the page's own code, so a choice looks like its result. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.connector(style: ConnectorStyle, from: Offset, to: Offset, via: List<Offset> = emptyList()) {
    fun end(at: Offset, side: ShapeSide) = ShapeConnections.End(Offset(at.x * size.width, at.y * size.height), side)
    // Drawn as on a page 600 units wide whose unit is one dp here, then scaled to fractions of this box.
    val page = 300.dp.toPx()
    val stroke = ShapeConnections.draw(InkStroke("Fineliner", 0, 3f, emptyList()), style, end(from, ShapeSide.Right), end(to, ShapeSide.Left), page, page, true, bends = via.map { Offset(it.x * size.width, it.y * size.height) })
    outline(stroke.points.map { Offset(it.x * page / size.width, it.y * page / size.height) to it.pressure }, 1.6.dp.toPx())
}

@get:StringRes private val ConnectorPath.label get() = when (this) {
    ConnectorPath.Straight -> R.string.connect_path_straight
    ConnectorPath.Elbow -> R.string.connect_path_elbow
    ConnectorPath.Curved -> R.string.connect_path_curved
    ConnectorPath.Free -> R.string.connect_path_free
}

@get:StringRes private val ConnectorEnd.label get() = when (this) {
    ConnectorEnd.None -> R.string.connect_end_none
    ConnectorEnd.Arrow -> R.string.connect_end_arrow
    ConnectorEnd.Triangle -> R.string.connect_end_triangle
    ConnectorEnd.TriangleOpen -> R.string.connect_end_triangle_open
    ConnectorEnd.Circle -> R.string.connect_end_circle
    ConnectorEnd.CircleOpen -> R.string.connect_end_circle_open
    ConnectorEnd.Diamond -> R.string.connect_end_diamond
    ConnectorEnd.DiamondOpen -> R.string.connect_end_diamond_open
    ConnectorEnd.Bar -> R.string.connect_end_bar
}

@Composable
private fun Heading(text: String) = Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ChromeInk)

/** How the selected arrow is drawn. Every choice shows on the page at once and is one undo step. */
@Composable
private fun ConnectorSheet(stroke: InkStroke, style: ConnectorStyle, canvas: () -> InkCanvasView?, onDismiss: () -> Unit, onPickFromPage: ((Int) -> Unit) -> Unit) {
    fun set(next: ConnectorStyle, change: (InkStroke) -> InkStroke = { it }) { canvas()?.connect?.restyle(stroke.id, next, change) }
    val dpi = androidx.compose.ui.platform.LocalResources.current.displayMetrics.xdpi
    fun millimetres(units: Float) = brushWidthMillimetres(units, canvas()?.width ?: 0, dpi)
    var colours by rememberSaveable { mutableStateOf(false) }
    ToolDialog(stringResource(R.string.connect_style_title), onDismiss, tag = "Arrow style") {
        Heading(stringResource(R.string.connect_path))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // An arrow drawn by hand can also stay as it was drawn.
            ConnectorPath.entries.filter { it != ConnectorPath.Free || style.path == it }.forEach { path ->
                val options = if (path == ConnectorPath.Elbow) listOf(false, true) else listOf(style.rounded)
                options.forEach { round ->
                    val next = style.copy(path = path, rounded = round)
                    val label = if (path == ConnectorPath.Elbow) stringResource(if (round) R.string.connect_corners_round else R.string.connect_corners_sharp) else stringResource(path.label)
                    Choice(label, "connector-path-${path.name.lowercase()}" + if (path == ConnectorPath.Elbow) (if (round) "-round" else "-sharp") else "", style.path == path && (path != ConnectorPath.Elbow || style.rounded == round),
                        Modifier.weight(1f), { set(next) }) { connector(ConnectorStyle(path, ConnectorEnd.None, ConnectorEnd.None, round), Offset(.05f, .1f), Offset(.95f, .9f), if (path == ConnectorPath.Free) listOf(Offset(.45f, .15f), Offset(.3f, .75f)) else emptyList()) }
                }
            }
        }
        if (style.path == ConnectorPath.Elbow && canvas()?.connect?.bent(stroke) == true) OutlinedButton({ canvas()?.connect?.straighten(stroke.id) }, Modifier.fillMaxWidth().testTag("connector-reset-path"), shape = RoundedCornerShape(12.dp)) {
            Text(stringResource(R.string.connect_reset_path), textAlign = TextAlign.Center)
        }
        for (first in listOf(true, false)) {
            Heading(stringResource(if (first) R.string.connect_tip_start else R.string.connect_tip_end))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ConnectorEnd.entries.forEach { end ->
                    Choice(stringResource(end.label), "connector-${if (first) "start" else "end"}-${end.name.lowercase()}", (if (first) style.start else style.end) == end, Modifier.width(52.dp),
                        { set(if (first) style.copy(start = end) else style.copy(end = end)) }) {
                        connector(ConnectorStyle(ConnectorPath.Straight, if (first) end else ConnectorEnd.None, if (first) ConnectorEnd.None else end), Offset(.05f, .5f), Offset(.95f, .5f))
                    }
                }
            }
        }
        Heading(stringResource(R.string.editor_line_style))
        ShapeLineStyleChoices(stroke.lineStyle) { line -> set(style) { it.copy(lineStyle = line.name.lowercase()) } }
        CommitSlider(stringResource(R.string.editor_line_width), stroke.width, .5f..16f, { stringResource(R.string.editor_width_mm, millimetres(it)) }) { width -> set(style) { it.copy(width = width) } }
        CommitSlider(stringResource(R.string.brush_opacity), (stroke.color ushr 24) / 255f, .1f..1f, { "${(it * 100).roundToInt()}%" }) { alpha ->
            set(style) { it.copy(color = (it.color and 0xFFFFFF) or ((alpha * 255).roundToInt() shl 24)) }
        }
        OutlinedButton({ colours = !colours }, Modifier.fillMaxWidth().testTag("connector-colour"), shape = RoundedCornerShape(12.dp)) {
            Surface(Modifier.size(18.dp).clip(RoundedCornerShape(9.dp)), color = androidx.compose.ui.graphics.Color(stroke.color), border = BorderStroke(1.dp, ChromeLine), shape = RoundedCornerShape(9.dp)) {}
            Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.tools_colors))
        }
        val alpha = stroke.color and (0xFF shl 24)
        if (colours) InkColorOptions(stroke.color, { colour -> set(style) { it.copy(color = (colour and 0xFFFFFF) or alpha) } }, { receiver -> onDismiss(); onPickFromPage(receiver) })
        var isDefault by remember(style) { mutableStateOf(canvas()?.connect?.defaultStyle == style) }
        OutlinedButton({ canvas()?.connect?.defaultStyle = style; isDefault = true }, Modifier.fillMaxWidth().testTag("connector-default"), enabled = !isDefault, shape = RoundedCornerShape(12.dp)) {
            Text(stringResource(if (isDefault) R.string.connect_is_default else R.string.connect_use_default), textAlign = TextAlign.Center)
        }
    }
}

/** A slider that reports once, when it is let go, so a drag is one undo step. */
@Composable
private fun CommitSlider(name: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: @Composable (Float) -> String, onCommit: (Float) -> Unit) {
    var current by remember(value) { mutableFloatStateOf(value.coerceIn(range)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(112.dp), fontSize = 13.sp, color = ChromeInk)
        Slider(current, { current = it }, Modifier.weight(1f).semantics { contentDescription = name }, valueRange = range, onValueChangeFinished = { onCommit(current) })
        Text(shown(current), Modifier.width(60.dp), fontSize = 12.sp, color = ChromeMuted, textAlign = TextAlign.End)
    }
}

/** Words on an arrow or in the middle of a shape. */
@Composable
private fun WordsSheet(stroke: InkStroke, canvas: () -> InkCanvasView?, onDismiss: () -> Unit) {
    val old = remember(stroke.id) { canvas()?.connect?.wordsOf(stroke.id) }
    var words by rememberSaveable(stroke.id) { mutableStateOf(old?.text.orEmpty()) }
    var size by rememberSaveable(stroke.id) { mutableFloatStateOf(old?.size ?: ConnectTool.DEFAULT_SIZE) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    ToolDialog(stringResource(if (ShapeConnections.isConnector(stroke)) R.string.connect_words_arrow else R.string.connect_words_shape), onDismiss, tag = "Text",
        footer = {
            Button({ canvas()?.connect?.write(stroke.id, words, size, null); onDismiss() }, Modifier.fillMaxWidth().testTag("connect-words-apply"), enabled = words.isNotBlank() || old != null, shape = RoundedCornerShape(12.dp)) {
                Text(stringResource(R.string.editor_apply_text))
            }
        }) {
        OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth().focusRequester(focus).testTag("connect-words"), label = { Text(stringResource(R.string.editor_field_text)) }, maxLines = 5)
        Text(stringResource(R.string.editor_text_size_value, size.roundToInt()), fontSize = 13.sp, color = ChromeInk)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(10, 14, 18, 24, 32).forEach { step ->
                FilterChip(size.roundToInt() == step, { size = step.toFloat() }, { Text("$step", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }, Modifier.weight(1f).testTag("connect-size-$step"))
            }
        }
    }
}
