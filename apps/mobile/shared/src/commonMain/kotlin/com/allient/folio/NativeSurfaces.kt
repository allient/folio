package com.allient.folio

/**
 * Ink and the reader are drawn by each platform's own engine, behind these interfaces: the common code (the library,
 * the notebook model, backups) talks to an [InkSurface] and a [ReaderEngine] and never to Ink, PencilKit or PDFKit.
 * Android has its own engines in `androidApp`; iOS registers PencilKit and PDFKit through a [NativeSurfaceFactory].
 */

/** What a pen does. */
enum class InkToolKind { PEN, HIGHLIGHTER, ERASER }

class InkTool(val kind: InkToolKind, /** ARGB. */ val color: Int, /** In page units, as [InkStroke.width]. */ val width: Float)

/** A stroke as a native canvas hands it over: the colour, width and points, in page fractions (0..1 across and down). */
class NativeStroke(val brush: String, val color: Int, val width: Float, val points: List<InkPoint>) {
    fun toInkStroke(id: String = newId()) = InkStroke(brush, color, width, points, id = id)
}

fun InkStroke.toNative() = NativeStroke(brush, color, width, points)

/** Told by an [InkSurface] when the drawing changes (a stroke was added, erased or undone). */
interface InkSurfaceListener {
    fun strokesChanged(strokes: List<NativeStroke>)
}

/** A canvas the person writes on with a pen, finger or Apple Pencil. */
interface InkSurface {
    /** The platform's view (a `UIView` on iOS), put on screen by the host. */
    val nativeView: Any
    var tool: InkTool
    var listener: InkSurfaceListener?
    /** Replaces the drawing. Does not call the listener. */
    fun show(strokes: List<NativeStroke>)
    fun strokes(): List<NativeStroke>
    fun undo()
    fun redo()
    fun canUndo(): Boolean
    fun canRedo(): Boolean
    fun close()
}

/** One search result: the page (from 0) and the words around it. */
class ReaderHit(val page: Int, val snippet: String)

/** Told by a [ReaderEngine] when the visible page changes. */
interface ReaderListener {
    fun pageChanged(page: Int, pageCount: Int)
}

/** A PDF shown and searched by the platform. */
interface ReaderEngine {
    val nativeView: Any
    var listener: ReaderListener?
    /** Opens the file at [path]; false when it is not a readable PDF. */
    fun open(path: String): Boolean
    fun pageCount(): Int
    fun page(): Int
    fun goTo(page: Int)
    fun search(query: String): List<ReaderHit>
    fun close()
}

/** Makes the native surfaces; the iOS app registers one at start-up. */
interface NativeSurfaceFactory {
    fun ink(): InkSurface
    fun reader(): ReaderEngine
    /** A small PDF to try the reader with when no book was picked. */
    fun samplePdfPath(): String
}

object NativeSurfaces {
    var factory: NativeSurfaceFactory? = null
}
