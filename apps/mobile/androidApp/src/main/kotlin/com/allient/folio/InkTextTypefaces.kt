package com.allient.folio

import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
import android.util.Log
import android.util.LruCache
import java.io.File

/**
 * The one place that turns a text block's font into a [Typeface], for drawing (NotebookRenderer: editor, page cache,
 * thumbnails, exports) and for measuring (InkCanvasView hit tests and selection), so both always agree.
 *
 * A block with [InkText.fontFiles] uses those files: the first is the primary face, the rest cover characters it lacks
 * (API 29+, through a fallback chain that ends in the system fonts; before that only the primary file is loaded and
 * Android's own fallback covers other scripts). A missing or unreadable file never crashes: the block draws with its
 * built-in [InkText.font] and the failure is logged once.
 */
internal object InkTextTypefaces {
    private const val TAG = "InkTextTypefaces"
    /** Loaded faces by file list. Drawing runs on the main thread and on export workers; LruCache is synchronized. */
    private val loaded = LruCache<List<String>, Typeface>(32)
    private val failed = java.util.Collections.synchronizedSet(mutableSetOf<List<String>>())

    fun typeface(text: InkText): Typeface {
        val style = when { text.bold && text.italic -> Typeface.BOLD_ITALIC; text.bold -> Typeface.BOLD; text.italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        val base = text.fontFiles.takeIf { it.isNotEmpty() }?.let(::load)
            ?: return Typeface.create(when (text.font) { "Serif" -> Typeface.SERIF; "Mono" -> Typeface.MONOSPACE; else -> Typeface.SANS_SERIF }, style)
        // An imported document's file is already its bold or italic face; only the style bits it lacks are synthesized.
        val bold = text.bold && !base.isBold
        val italic = text.italic && !base.isItalic
        if (!bold && !italic) return base
        val wantBold = bold || base.isBold
        val wantItalic = italic || base.isItalic
        return Typeface.create(base, when { wantBold && wantItalic -> Typeface.BOLD_ITALIC; wantBold -> Typeface.BOLD; else -> Typeface.ITALIC })
    }

    private fun load(files: List<String>): Typeface? {
        loaded.get(files)?.let { return it }
        if (files in failed) return null
        val typeface = try {
            require(File(files.first()).isFile) { "Font file is missing" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) chain(files) else Typeface.createFromFile(File(files.first()))
        } catch (error: Exception) {
            if (failed.add(files)) Log.w(TAG, "Font files unusable; using the built-in font", error)
            return null
        }
        loaded.put(files, typeface)
        return typeface
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun chain(files: List<String>): Typeface {
        fun family(path: String) = FontFamily.Builder(Font.Builder(File(path)).build()).build()
        val builder = Typeface.CustomFallbackBuilder(family(files.first()))
        // A fallback that can't be read is skipped; the primary face must load.
        files.drop(1).take(Typeface.CustomFallbackBuilder.getMaxCustomFallbackCount() - 1).forEach { path ->
            runCatching { builder.addCustomFallback(family(path)) }.onFailure { if (failed.add(listOf(path))) Log.w(TAG, "Fallback font unusable", it) }
        }
        return builder.setSystemFallback("sans-serif").build()
    }
}
