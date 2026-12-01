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
        Surface(modifier, color = Color.White, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, ChromeLine), shadowElevation = 2.dp) {
            Row(Modifier.padding(2.dp), verticalAlignment = Alignment.CenterVertically) {
                InkToolButton(InkIcon.Expand, stringResource(R.string.tools_canvas_map_show), { setCollapsed(false) }, buttonSize = 34.dp, iconSize = 18.dp, tag = "Show canvas map")
                Text("${(zoom * 100).toInt()}%", fontSize = 10.sp, modifier = Modifier.clickable(onClick = onZoom).padding(horizontal = 4.dp, vertical = 8.dp))
                InkToolButton(InkIcon.Search, stringResource(R.string.tools_canvas_back_to_content), onLocate, buttonSize = 34.dp, iconSize = 18.dp, tag = "Back to content")
            }
        }
        return
    }
    val bounds = remember(page) { worldContentBounds(page) }
    val spanX = 1f / zoom
    val left = minOf(bounds.left, pins.minOfOrNull { it.x } ?: bounds.left, x-spanX/2) - .2f
    val right = maxOf(bounds.right, pins.maxOfOrNull { it.x } ?: bounds.right, x+spanX/2) + .2f
    val top = minOf(bounds.top, pins.minOfOrNull { it.y } ?: bounds.top, y-spanY/2) - .2f
    val bottom = maxOf(bounds.bottom, pins.maxOfOrNull { it.y } ?: bounds.bottom, y+spanY/2) + .2f
    Surface(modifier, color = Color.White, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, ChromeLine), shadowElevation = 2.dp) {
        Column(Modifier.padding(6.dp)) {
            val mapDescription = stringResource(R.string.tools_canvas_map)
            Canvas(Modifier.size(140.dp, 82.dp).semantics { contentDescription = mapDescription }
                .pointerInput(left, right, top, bottom) { detectTapGestures { onJump(left + it.x/size.width*(right-left), top + it.y/size.height*(bottom-top)) } }) {
                fun point(px: Float, py: Float) = Offset((px-left)/(right-left)*size.width, (py-top)/(bottom-top)*size.height)
                drawRect(Color(0xFFF5F5F3))
                page.strokes.forEach { stroke -> stroke.points.zipWithNext().forEach { (a,b) -> drawLine(Color(stroke.color), point(a.x,a.y), point(b.x,b.y), 1.dp.toPx()) } }
                page.images.forEach { drawRect(Color.LightGray, point(it.x,it.y), Size(it.width/(right-left)*size.width,it.height/(bottom-top)*size.height)) }
                page.texts.forEach { drawCircle(ChromeMuted, 2.dp.toPx(), point(it.x,it.y)) }
                pins.forEach { drawCircle(Color(0xFF287463), 3.dp.toPx(), point(it.x,it.y)) }
                drawRect(Color(0x443B79A8), point(x-spanX/2,y-spanY/2), Size(spanX/(right-left)*size.width, spanY/(bottom-top)*size.height))
                drawRect(Color(0xFF376CA3), point(x-spanX/2,y-spanY/2), Size(spanX/(right-left)*size.width, spanY/(bottom-top)*size.height), style = Stroke(1.dp.toPx()))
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
