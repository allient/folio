package com.allient.folio.desktop

import com.allient.folio.InkText
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.Typeface
import org.jetbrains.skia.shaper.Shaper
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Line height of Android's built-in sans and mono faces, in font sizes: lines sit where they do on the tablet. */
internal const val ROBOTO_SPACING = 1.171875f
private const val SERIF_SPACING = 1.362f

/** The faces of typed text: a note's own font files, or the computer's nearest face to Android's built-in ones. */
internal object Fonts {
    private val sans = arrayOf("Roboto", "Helvetica Neue", "Segoe UI", "Noto Sans", "Arial")
    private val serif = arrayOf("Noto Serif", "Georgia", "Times New Roman")
    private val mono = arrayOf("Droid Sans Mono", "Menlo", "Consolas", "DejaVu Sans Mono", "Courier New")
    private val files = ConcurrentHashMap<String, Result<Typeface>>()
    // A shaper is not thread-safe, and pages are drawn on several workers.
    private val shaper = ThreadLocal.withInitial { Shaper.make(FontMgr.default) }

    private fun file(text: InkText?): Typeface? = text?.fontFiles?.firstOrNull()?.let { path ->
        files.getOrPut(path) { runCatching { check(File(path).isFile); checkNotNull(FontMgr.default.makeFromFile(path)) } }.getOrNull()
    }

    fun font(text: InkText?, size: Float): Font {
        file(text)?.let { face ->
            return Font(face, size).apply { isEmboldened = text!!.bold && !face.isBold; if (text.italic && !face.isItalic) skewX = -.25f }
        }
        val style = when { text == null -> FontStyle.NORMAL; text.bold && text.italic -> FontStyle.BOLD_ITALIC; text.bold -> FontStyle.BOLD; text.italic -> FontStyle.ITALIC; else -> FontStyle.NORMAL }
        return system(when (text?.font) { "Serif" -> serif; "Mono" -> mono; else -> sans }, style, size)
    }

    fun mono(size: Float) = system(mono, FontStyle.NORMAL, size)
    private fun system(names: Array<String>, style: FontStyle, size: Float) = Font(names.firstNotNullOfOrNull { FontMgr.default.matchFamilyStyle(it, style) } ?: FontMgr.default.legacyMakeTypeface("", style), size)

    fun spacing(text: InkText?, font: Font): Float = when {
        file(text) != null -> font.metrics.run { descent - ascent + leading }
        text?.font == "Serif" -> font.size * SERIF_SPACING
        else -> font.size * ROBOTO_SPACING
    }

    /** [text] shaped with [font], taking other faces of the computer for the characters it lacks. */
    fun line(text: String, font: Font): TextLine = shaper.get().shapeLine(text, font)
}
