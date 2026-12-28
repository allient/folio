package com.allient.folio

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun InfiniteCanvasNavigator(page: NotebookPage, pins: List<CanvasPin>, x: Float, y: Float, zoom: Float, spanY: Float,
    onJump: (Float, Float) -> Unit, onLocate: () -> Unit, onPins: () -> Unit, onZoom: () -> Unit, modifier: Modifier = Modifier) {
    // Open by default; folding it to a small bar is remembered for every canvas (`editor` preferences).
    val preferences = LocalContext.current.let { context -> remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) } }
    var collapsed by remember { mutableStateOf(preferences.getBoolean("canvas-map-collapsed", false)) }
    fun setCollapsed(value: Boolean) { collapsed = value; preferences.edit().putBoolean("canvas-map-collapsed", value).apply() }
    if (collapsed) {
        Surface(modifier, color = FolioColors.Surface, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, ChromeLine), shadowElevation = 2.dp) {
            Row(Modifier.padding(2.dp), verticalAlignment = Alignment.CenterVertically) {
                InkToolButton(InkIcon.Expand, stringResource(R.string.tools_canvas_map_show), { setCollapsed(false) }, buttonSize = 34.dp, iconSize = 18.dp, tag = "Show canvas map")
                Text("${(zoom * 100).toInt()}%", fontSize = 10.sp, modifier = Modifier.clickable(onClick = onZoom).padding(horizontal = 4.dp, vertical = 8.dp))
                InkToolButton(InkIcon.Search, stringResource(R.string.tools_canvas_back_to_content), onLocate, buttonSize = 34.dp, iconSize = 18.dp, tag = "Back to content")
            }
        }
        return
    }
    val bounds = remember(page) { worldContentBounds(page) }
    // A few hundred pixels cannot show every point of the ink: a reduced copy is drawn, made again only when the strokes change.
    val lines = remember(page.strokes) { mapLines(mapStrokes(page.strokes)) }
    val inkPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND } }
    val spanX = 1f / zoom
    val left = minOf(bounds.left, pins.minOfOrNull { it.x } ?: bounds.left, x-spanX/2) - .2f
    val right = maxOf(bounds.right, pins.maxOfOrNull { it.x } ?: bounds.right, x+spanX/2) + .2f
    val top = minOf(bounds.top, pins.minOfOrNull { it.y } ?: bounds.top, y-spanY/2) - .2f
    val bottom = maxOf(bounds.bottom, pins.maxOfOrNull { it.y } ?: bounds.bottom, y+spanY/2) + .2f
    Surface(modifier, color = FolioColors.Surface, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, ChromeLine), shadowElevation = 2.dp) {
        Column(Modifier.padding(6.dp)) {
            val mapDescription = stringResource(R.string.tools_canvas_map)
            Canvas(Modifier.size(140.dp, 82.dp).semantics { contentDescription = mapDescription }
                .pointerInput(left, right, top, bottom) { detectTapGestures { onJump(left + it.x/size.width*(right-left), top + it.y/size.height*(bottom-top)) } }) {
                fun point(px: Float, py: Float) = Offset((px-left)/(right-left)*size.width, (py-top)/(bottom-top)*size.height)
                // The page's own paper: the ink keeps its colours, and dark ink on a dark tile could not be seen.
                drawRect(Color(PagePaper.argb(page.paperColor)))
                inkPaint.strokeWidth = 1.dp.toPx()
                lines.forEach { group ->
                    for (j in group.world.indices step 2) {
                        group.pixels[j] = (group.world[j] - left) / (right - left) * size.width
                        group.pixels[j + 1] = (group.world[j + 1] - top) / (bottom - top) * size.height
                    }
                    inkPaint.color = group.color
                    drawContext.canvas.nativeCanvas.drawLines(group.pixels, inkPaint)
                }
                page.images.forEach { drawRect(FolioColors.PageEdge, point(it.x,it.y), Size(it.width/(right-left)*size.width,it.height/(bottom-top)*size.height)) }
                page.texts.forEach { drawCircle(ChromeMuted, 2.dp.toPx(), point(it.x,it.y)) }
                pins.forEach { drawCircle(FolioColors.SageStrong, 3.dp.toPx(), point(it.x,it.y)) }
                drawRect(FolioColors.Selection.copy(alpha = .27f), point(x-spanX/2,y-spanY/2), Size(spanX/(right-left)*size.width, spanY/(bottom-top)*size.height))
                drawRect(FolioColors.Selection, point(x-spanX/2,y-spanY/2), Size(spanX/(right-left)*size.width, spanY/(bottom-top)*size.height), style = Stroke(1.dp.toPx()))
            }
            Text(stringResource(R.string.tools_canvas_position, (zoom * 100).toInt(), (x * 600).toInt(), (y * 960).toInt()), fontSize = 9.sp)
            Row {
                InkToolButton(InkIcon.Collapse, stringResource(R.string.tools_canvas_map_hide), { setCollapsed(true) }, buttonSize = 34.dp, iconSize = 18.dp, tag = "Hide canvas map")
                InkToolButton(InkIcon.Search, stringResource(R.string.tools_canvas_back_to_content), onLocate, buttonSize = 34.dp, iconSize = 18.dp, tag = "Back to content")
                InkToolButton(InkIcon.Zoom, stringResource(R.string.editor_sheet_zoom), onZoom, buttonSize = 34.dp, iconSize = 18.dp, tag = "Zoom settings")
                InkToolButton(InkIcon.Tag, stringResource(R.string.tools_canvas_open_pins), onPins, buttonSize = 34.dp, iconSize = 18.dp, tag = "Open canvas pins")
                Text(pluralStringResource(R.plurals.tools_canvas_pins, pins.size, pins.size), fontSize = 10.sp, modifier = Modifier.padding(top = 9.dp))
            }
        }
    }
}

internal const val MAP_MAX_STROKES = 2500
internal const val MAP_POINTS = 6
/** A stroke reduced for the canvas map: its colour and a few points as x, y, x, y… in page units. */
internal class MapStroke(val color: Int, val xy: FloatArray)
/**
 * What the map draws of [strokes]: at most [MAP_MAX_STROKES] of them, thinned evenly, each with at most [MAP_POINTS] points.
 * The map is a few hundred pixels wide, so more detail is invisible; drawing every segment of a canvas used for months
 * (hundreds of thousands) on each pan and zoom froze the app when it opened.
 */
internal fun mapStrokes(strokes: List<InkStroke>): List<MapStroke> {
    val step = ((strokes.size + MAP_MAX_STROKES - 1) / MAP_MAX_STROKES).coerceAtLeast(1)
    val result = ArrayList<MapStroke>(minOf(strokes.size, MAP_MAX_STROKES))
    var i = 0
    while (i < strokes.size) {
        val stroke = strokes[i]
        i += step
        val points = stroke.points
        if (points.isEmpty()) continue
        val keep = minOf(points.size, MAP_POINTS)
        val xy = FloatArray(keep * 2)
        for (k in 0 until keep) {
            val point = points[if (keep == 1) 0 else k * (points.size - 1) / (keep - 1)]
            xy[k * 2] = point.x; xy[k * 2 + 1] = point.y
        }
        result += MapStroke(stroke.color, xy)
    }
    return result
}

/** The map's segments of one colour as x1, y1, x2, y2… in page units, with room to turn them into pixels without allocating. */
private class MapLines(val color: Int, val world: FloatArray) { val pixels = FloatArray(world.size) }

private fun mapLines(strokes: List<MapStroke>): List<MapLines> = strokes.groupBy { it.color }.map { (color, group) ->
    val segments = ArrayList<Float>()
    group.forEach { stroke ->
        val count = stroke.xy.size / 2
        // A dot is a segment to itself.
        if (count == 1) segments.addAll(listOf(stroke.xy[0], stroke.xy[1], stroke.xy[0], stroke.xy[1]))
        else for (k in 0 until count - 1) segments.addAll(listOf(stroke.xy[k * 2], stroke.xy[k * 2 + 1], stroke.xy[k * 2 + 2], stroke.xy[k * 2 + 3]))
    }
    MapLines(color, segments.toFloatArray())
}
