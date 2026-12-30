package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/** How the editor shows a page: height over width ([aspect], 0 = fill the view) and its width in pixels at the default zoom ([widthPx], 0 = the view's). */
internal class PageFrame(val aspect: Float, val widthPx: Int)

/**
 * A portrait page has one shape on a device: the one the editor's drawing area had the first time it filled a portrait
 * display ([FullPageShape]). It is recorded once and kept, because page coordinates are parts of the page's width
 * and height: bars that come and go, split screen, a freeform window or landscape must never stretch ink already written.
 * Split screen, and a notebook beside a book ([inSplitView]), show the page at full width and scroll; landscape keeps its
 * portrait width, centred, and scrolls; full screen in portrait shows it whole. A notebook from a landscape document has
 * its own [wideAspect].
 */
@Composable
internal fun rememberPageFrame(preferences: SharedPreferences, wideAspect: Float?, infinite: Boolean, focusMode: Boolean, inSplitView: Boolean, viewWidth: Int, viewHeight: Int, endlessPage: Boolean = false): PageFrame {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val reduced = remember(configuration) { context.isReducedWindow() }
    val landscape = remember(configuration) { context.displayIsLandscape() }
    var portrait by remember(configuration) { mutableStateOf(FullPageShape.read(preferences, context)) }
    val fills = !focusMode && !reduced && !landscape && !inSplitView
    LaunchedEffect(fills, viewWidth, viewHeight) {
        if (portrait == null && fills && !infinite && viewWidth > 0 && viewHeight > 0) {
            // The shape stays for good, so not the size of a layout that is still settling.
            kotlinx.coroutines.delay(400)
            FullPageShape.save(preferences, viewWidth, viewHeight)
            portrait = viewHeight.toFloat() / viewWidth to viewWidth
        }
    }
    val aspect = wideAspect ?: when {
        infinite -> 0f
        portrait != null -> portrait!!.first
        landscape || (inSplitView && !reduced) -> context.displayPortraitAspect()
        reduced -> context.estimatedFullPageAspect(viewWidth, viewHeight)
        else -> 0f
    }
    // A page shown whole is as wide as the view, or narrower when that is what it takes.
    val whole = wideAspect != null || (aspect > 0f && !landscape && !reduced && !inSplitView)
    val width = when {
        whole -> (viewHeight / aspect).roundToInt().takeIf { viewHeight > 0 && it < viewWidth } ?: 0
        !landscape || reduced || (infinite && !endlessPage) -> 0
        else -> portrait?.second?.takeIf { it > 0 } ?: context.estimatedPortraitPageWidth(viewWidth)
    }
    return PageFrame(aspect, width)
}
