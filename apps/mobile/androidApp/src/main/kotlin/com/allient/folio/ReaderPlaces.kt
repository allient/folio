package com.allient.folio

import android.content.SharedPreferences
import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.allient.folio.reader.PageParts
import com.allient.folio.reader.PartBox
import com.allient.folio.reader.PartPlace
import com.allient.folio.reader.PartStep
import com.allient.folio.reader.ReadingTrail
import com.allient.folio.reader.indexOf

/** Where the person has been in each open book, kept while the reader is open (also when the screen turns or the book changes). */
internal class ReadingPlaces {
    private val trails = mutableStateMapOf<String, ReadingTrail>()
    /** The part of the page on screen, while a PDF is read by parts. */
    var part by mutableStateOf(PartPlace(-1))

    fun trail(book: String?): ReadingTrail = trails[book.orEmpty()] ?: ReadingTrail()
    fun leave(book: String?, here: String) { trails[book.orEmpty()] = trail(book).leaving(here) }
    /** Takes one step on the trail and says where it leads. */
    fun walk(book: String?, here: String, forward: Boolean): String? =
        trail(book).let { if (forward) it.goForward(here) else it.goBack(here) }?.let { (place, trail) -> trails[book.orEmpty()] = trail; place }
}

/** A PDF read by parts ([PageParts]). The division is kept with the book: a paper in two columns says nothing about the next book. */
internal class PartsReading(private val settings: SharedPreferences, private val book: String?, private val places: ReadingPlaces) {
    var parts by mutableStateOf(PageParts.of(settings.getString("parts.$book", null)))
        private set
    /** Width over height of the room a page has. */
    var viewAspect by mutableFloatStateOf(0f)

    fun use(next: PageParts?) {
        parts = next
        places.part = PartPlace(-1)
        settings.edit().apply { if (next == null) remove("parts.$book") else putString("parts.$book", next.stored()) }.apply()
    }

    /** The steps of [page], inside [crop] or else its content; empty until the page has been measured. */
    fun steps(session: PdfReaderSession, page: Int, crop: RectF?): List<PartStep> {
        val division = parts ?: return emptyList()
        val frame = division.areaOn(page) ?: (crop ?: session.knownContentBounds(page))?.toPartBox() ?: return emptyList()
        val aspect = session.knownAspect(page) ?: return emptyList()
        if (viewAspect <= 0f) return emptyList()
        return division.steps(frame, aspect, viewAspect)
    }

    private fun placeOn(page: Int) = places.part.takeIf { it.page == page } ?: PartPlace(page)

    /** What of [page] shows now, and how far through the page that is. */
    fun step(session: PdfReaderSession, page: Int, crop: RectF?): Pair<PartStep, String>? {
        val steps = steps(session, page, crop).ifEmpty { return null }
        val index = steps.indexOf(placeOn(page))
        return steps[index] to "${index + 1}/${steps.size}"
    }

    /** Shows the part of [page] that holds a point of it, once the page has been measured. */
    fun show(session: PdfReaderSession, page: Int, crop: RectF?, x: Float, y: Float) {
        steps(session, page, crop).firstOrNull { x in it.box.left..it.box.right && y in it.box.top..it.box.bottom }?.let { places.part = PartPlace(page, it.part, it.window) }
    }

    /** One part on or back; the page to show after it, which is another one past the last part and before the first. */
    fun turn(session: PdfReaderSession, page: Int, crop: RectF?, forward: Boolean): Int {
        val steps = steps(session, page, crop)
        val next = steps.getOrNull(steps.indexOf(placeOn(page)) + if (forward) 1 else -1)
        val other = page + if (forward) 1 else -1
        when {
            next != null -> places.part = PartPlace(page, next.part, next.window)
            other in 0 until session.pageCount -> { places.part = if (forward) PartPlace(other) else PartPlace.lastOf(other); return other }
        }
        return page
    }
}

internal fun RectF.toPartBox() = PartBox(left, top, right, bottom)
internal fun PartBox.toRectF() = RectF(left, top, right, bottom)
