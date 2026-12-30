package com.allient.folio

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Which place of an enlarged page shows: the page's height [at] (a fraction) stands [inset] of the screen below its top. */
internal data class Landing(val at: Float, val inset: Float = 0f) {
    companion object {
        /** Past the page's edges: the view stops at its first and its last screen. */
        val Top = Landing(-1f)
        val End = Landing(2f)
        fun show(y: Float) = Landing(y, .25f)
    }
}

/**
 * One PDF page alone on the screen, enlarged (Fit Width or zoomed in), is read one screen after another before the page
 * turns. The view knows its screens; this says which view that is and where the next page starts.
 */
internal class PageScreens {
    private var view: PdfPageReaderView? = null
    private var next: Pair<Int, Landing>? = null

    fun use(view: PdfPageReaderView?) { this.view = view }
    /** Moves by a screen inside [page]; false when the page has no more, or shows whole. */
    fun step(page: Int, forward: Boolean): Boolean = view?.takeIf { it.isAttachedToWindow && it.shownPage == page }?.step(forward) == true
    /** The page [page] opens at [landing] when it shows. */
    fun open(page: Int, landing: Landing) { next = page to landing }
    /** Brings the line at [y] of [page] on the screen, now or when the page shows. */
    fun reveal(page: Int, y: Float) {
        val shown = view?.takeIf { it.isAttachedToWindow && it.shownPage == page }
        if (shown != null) shown.reveal(y) else open(page, Landing.show(y))
    }
    /** Where [page] opens; asked once, when it shows. */
    fun landing(page: Int): Landing = (next?.takeIf { it.first == page }?.second ?: Landing.Top).also { next = null }
}

/** Pages taller than the screen move by a screen, keeping the last line or two in sight; false when whole pages fit. */
internal suspend fun LazyListState.scrollScreen(page: Int, forward: Boolean, covered: Float): Boolean {
    val room = layoutInfo.viewportSize.height - covered
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == page } ?: return false
    if (room <= 0f || item.size <= layoutInfo.viewportSize.height * 1.05f) return false
    animateScrollBy((if (forward) 1 else -1) * room * .92f)
    return true
}

/** The room kept over a page: only what a camera or a window's title bar needs, so the text starts at the top. */
@Composable internal fun readerPageTop(): Dp = maxOf(WindowInsets.displayCutout.union(WindowInsets.captionBar).asPaddingValues().calculateTopPadding(), 4.dp)

/** How many of the pixels looked at in each row of [page], between the sides of [box], are clearly darker than its [paper]. */
internal fun inkRows(page: android.graphics.Bitmap, paper: Int, box: android.graphics.RectF): IntArray {
    fun light(colour: Int) = ((colour shr 16 and 255) * 3 + (colour shr 8 and 255) * 6 + (colour and 255)) / 10
    val left = (box.left * page.width).toInt().coerceIn(0, page.width - 1); val width = ((box.right * page.width).toInt() - left).coerceIn(1, page.width - left)
    val dark = light(paper) - 60; val row = IntArray(width)
    return IntArray(page.height) { y -> page.getPixels(row, 0, width, left, y, width, 1); var count = 0; var x = 0; while (x < width) { if (light(row[x]) < dark) count++; x += 2 }; count }
}

/** A place in the continuous list: its zoom, how far its pages are moved sideways and how far into the page the screen starts. */
internal class ListSpot(val zoom: Float, val panX: Float, val offset: Int)
