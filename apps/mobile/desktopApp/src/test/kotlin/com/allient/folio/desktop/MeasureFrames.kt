package com.allient.folio.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.allient.folio.NotebookPage
import org.jetbrains.skia.Picture
import org.jetbrains.skia.Rect
import kotlin.math.sin
import kotlin.system.measureTimeMillis

/** Prints how long recording takes and the time between frames while a page of N strokes (60 points each) zooms and moves. */
fun main() = application {
    Window(::exitApplication, rememberWindowState(size = DpSize(1180.dp, 820.dp)), title = "Folio: measuring", focusable = false) {
        var picture by remember { mutableStateOf<Picture?>(null) }
        var step by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(Unit) {
            for (count in listOf(500, 3000, 10000)) {
                val page = NotebookPage(template = "inf-dots:white:3", strokes = SampleLibrary.dense(count, 40, 4f))
                val recorded = measureTimeMillis { picture = PagePictures().picture(page, 1.6f) }
                repeat(5) { withFrameNanos { } }
                val times = LongArray(120); var last = withFrameNanos { it }
                for (i in times.indices) { step = i / 20f; val now = withFrameNanos { it }; times[i] = now - last; last = now }
                times.sort()
                println("$count strokes: recorded in $recorded ms, frame median ${times[60] / 1e6} ms, 95% ${times[114] / 1e6} ms, worst ${times.last() / 1e6} ms (${window.renderApi})")
            }
            exitApplication()
        }
        Canvas(Modifier.fillMaxSize()) {
            val shown = picture ?: return@Canvas
            // From everything in view to a closer look, moving sideways.
            val scale = size.width / (PAGE_UNITS * 4f) * (2f + 1.2f * sin(step)); val left = 300f * (1f + sin(step * .7f))
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save(); native.scale(scale, scale); native.translate(-left, 0f)
                native.clipRect(Rect(left, 0f, left + size.width / scale, size.height / scale))
                native.drawPicture(shown); native.restore()
            }
        }
    }
}
