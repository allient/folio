package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlin.reflect.KProperty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The PDF reader's zoom: one for the page views and one for the continuous scroll, each saved when it changes, so going
 * from one view to the other and back, or opening another book, keeps both (issue #49). As a delegate it is the zoom of the
 * view in use ([scrolling]).
 */
internal class PdfZoomState(private val settings: SharedPreferences, private val scrolling: () -> Boolean) {
    private var page by mutableFloatStateOf(settings.getFloat(PAGE, 1f).let { zoom ->
        // Before the scroll had its own zoom this one was shared.
        if (!settings.contains(SCROLL) && scrolling()) 1f else zoom
    })
    private var scroll by mutableFloatStateOf(if (settings.contains(SCROLL)) settings.getFloat(SCROLL, PdfScrollZoom.WHOLE_PAGE)
        else PdfScrollZoom.migrated(settings.getFloat(PAGE, 1f), scrolling(), settings.getBoolean("pdfContentFit", false) && settings.getBoolean("pdfFitWidth", false)))
    /** The scroll's zoom that shows a whole page in the reader as it is now; 0 until the view and the page are measured. */
    var wholePage by mutableFloatStateOf(0f)

    init { save() }

    /** The smallest zoom of the view in use. */
    val smallest: Float get() = if (scrolling()) wholePage.takeIf { it > 0f } ?: 1f else 1f

    operator fun getValue(owner: Any?, property: KProperty<*>): Float = if (scrolling()) PdfScrollZoom.shown(scroll, smallest) else page

    operator fun setValue(owner: Any?, property: KProperty<*>, value: Float) {
        if (scrolling()) scroll = PdfScrollZoom.saved(value, smallest) else page = value
        save()
    }

    /** The zoom "Reset Zoom" goes back to: the whole page, or the width while Fit Width is on. */
    fun resting(fitWidth: Boolean): Float = if (fitWidth) 1f else smallest

    /** Fit Screen, Fit Width and Reset start both views over. */
    fun rest(fitWidth: Boolean) {
        page = 1f; scroll = if (fitWidth) 1f else PdfScrollZoom.WHOLE_PAGE
        save()
    }

    private fun save() = settings.edit().putFloat(PAGE, page).putFloat(SCROLL, scroll).apply()

    private companion object {
        const val PAGE = "pdfZoom"
        const val SCROLL = "pdfScrollZoom"
    }
}

/**
 * Keeps [state]'s whole-page zoom in step with the reader's size and the shape of the page the scroll started on (one for
 * the book, so pages of other shapes do not change the zoom while scrolling). True once it is known; [onFirst] runs then.
 */
@Composable
internal fun measureWholePage(session: PdfReaderSession, page: Int, state: PdfZoomState, width: Dp, height: Dp, onFirst: () -> Unit): Boolean {
    var aspect by remember(session) { mutableFloatStateOf(0f) }
    LaunchedEffect(session) {
        aspect = try { withContext(Dispatchers.IO) { session.aspect(page) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { .707f } // The page itself reports what is wrong with it.
    }
    val density = LocalDensity.current
    // Read here, not in the effect: Compose does not follow what an effect reads, and the book then stayed blank.
    val whole = if (aspect > 0f) with(density) { PdfScrollZoom.wholePage(width.toPx(), height.toPx(), aspect) } else 0f
    SideEffect {
        if (whole <= 0f) return@SideEffect
        val first = state.wholePage <= 0f
        if (state.wholePage != whole) state.wholePage = whole
        if (first) onFirst()
    }
    return state.wholePage > 0f
}
