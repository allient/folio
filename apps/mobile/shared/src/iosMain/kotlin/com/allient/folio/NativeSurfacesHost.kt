package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIView

/** Puts a native view (a PencilKit canvas, a PDFKit view) in the Compose layout. */
@OptIn(ExperimentalForeignApi::class)
@Composable
fun NativeView(view: Any, modifier: Modifier = Modifier) {
    UIKitView(factory = { view as UIView }, modifier = modifier, update = {})
}

/**
 * What iPad shows until the notebook screens are ported: the native canvas to write on and the native reader to open
 * a PDF in, each behind its interface. It is how the two engines are tried on a device.
 */
@Composable
fun NativeSurfacesScreen(factory: NativeSurfaceFactory) {
    var tab by remember { mutableStateOf(0) }
    val ink = remember { factory.ink() }
    val reader = remember { factory.reader() }
    var strokeCount by remember { mutableStateOf(0) }
    var undoable by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf(emptyList<ReaderHit>()) }
    var opened by remember { mutableStateOf(false) }
    DisposableEffect(ink, reader) {
        ink.listener = object : InkSurfaceListener {
            override fun strokesChanged(strokes: List<NativeStroke>) { strokeCount = strokes.size; undoable = ink.canUndo() }
        }
        reader.listener = object : ReaderListener {
            override fun pageChanged(page0: Int, pageCount: Int) { page = "Page ${page0 + 1} of $pageCount" }
        }
        onDispose { ink.close(); reader.close() }
    }
    Column(Modifier.fillMaxSize().background(FolioBrand.Paper).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(tab == 0, { tab = 0 }, { Text("Write") })
            FilterChip(tab == 1, { tab = 1 }, { Text("Read") })
            Spacer(Modifier.weight(1f))
            if (tab == 0) {
                Text("Strokes: $strokeCount", color = FolioBrand.Ink)
                TextButton({ ink.undo(); strokeCount = ink.strokes().size; undoable = ink.canUndo() }, enabled = undoable) { Text("Undo") }
                TextButton({ ink.redo(); strokeCount = ink.strokes().size; undoable = ink.canUndo() }) { Text("Redo") }
            } else {
                if (!opened) TextButton({ opened = reader.open(factory.samplePdfPath()) }) { Text("Open sample PDF") }
                else Text(page, color = FolioBrand.Ink)
            }
        }
        if (tab == 1 && opened) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it; hits = if (it.length >= 2) reader.search(it) else emptyList() }, Modifier.weight(1f), singleLine = true, label = { Text("Search") })
            Text(if (query.length >= 2) "${hits.size} found" else "", Modifier.padding(start = 8.dp), color = FolioBrand.Ink)
            hits.firstOrNull()?.let { hit -> TextButton({ reader.goTo(hit.page) }) { Text("Go to page ${hit.page + 1}") } }
        }
        Box(Modifier.fillMaxSize().padding(8.dp)) {
            // UIKitView asks for its view once, so each tab gets its own.
            key(tab) { NativeView(if (tab == 0) ink.nativeView else reader.nativeView, Modifier.fillMaxSize()) }
        }
    }
}
