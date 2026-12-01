package com.allient.folio

import android.content.Context
import android.util.Log
import androidx.core.provider.FontRequest
import androidx.core.provider.FontsContractCompat
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Fonts for the writing systems a Word or PowerPoint file uses that the Office renderer's bundled fonts lack (Hindi
 * and the other Indic scripts, Thai, Hebrew…, issue #9). For each one, in order: the phone's own Noto font in
 * `/system/fonts`, then the free Noto font from Google Fonts through Google Play services (Android's Downloadable
 * Fonts: Play services fetches and caches it; Google learns only the font's name, never the document), then Folio's
 * bundled backup (`assets/fonts`, Devanagari only). The download step runs only when the user agreed to it
 * ([downloadsNeeded] says whether to ask); offline, or without Play services, it is skipped.
 */
internal class OfficeFonts(
    private val context: Context,
    /** The phone's fonts; tests pass another folder. */
    private val systemFontsDir: File = File(SYSTEM_FONTS),
) {
    /** One face handed to the renderer, registered under [family]. */
    class Font(val family: String, val weight: Int, val origin: String, val open: () -> InputStream)

    /**
     * The fonts [document] (a .docx or .pptx) needs; empty when the bundled fonts cover it or it can't be read.
     * [allowDownload]: the user agreed to fetch fonts the phone lacks from Google Fonts.
     */
    fun forDocument(document: File, allowDownload: Boolean = false): List<Font> {
        return scan(document).flatMap { system ->
            val fonts = systemFonts(system).ifEmpty { if (allowDownload) downloadedFonts(system) else emptyList() }.ifEmpty { bundledFonts(system) }
            if (fonts.isEmpty()) Log.w(TAG, "No font for ${system.name}")
            fonts
        }
    }

    /**
     * The writing systems [document] uses that would have no font without a download: the phone has none and Folio
     * bundles none (Devanagari has a bundled backup, so it is never asked for). Ask the user before importing with
     * `allowDownload` when this is not empty.
     */
    fun downloadsNeeded(document: File): Set<WritingSystem> =
        scan(document).filterTo(linkedSetOf()) { systemFonts(it).isEmpty() && bundledFonts(it).isEmpty() }

    private fun scan(document: File): Set<WritingSystem> = try { writingSystemsOf(document) } catch (error: Exception) {
        Log.w(TAG, "Could not scan the document for its writing systems", error)
        emptySet()
    }

    /** Scans the text parts of the package; markup is ASCII, so the raw XML can be scanned as is. */
    private fun writingSystemsOf(document: File): Set<WritingSystem> {
        val found = mutableSetOf<WritingSystem>()
        var budget = MAX_SCANNED_CHARS
        ZipFile(document).use { zip ->
            for (entry in zip.entries()) {
                if (entry.isDirectory || !entry.name.endsWith(".xml") || budget <= 0) continue
                zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { reader ->
                    val buffer = CharArray(CHUNK)
                    while (budget > 0) {
                        val read = reader.read(buffer)
                        if (read < 0) break
                        budget -= read
                        found += writingSystemsIn(java.nio.CharBuffer.wrap(buffer, 0, read))
                    }
                }
            }
        }
        return found
    }

    /**
     * The phone's Noto font for [system]: a static regular (with its bold when there is one) or a variable font.
     * File names follow AOSP (`NotoSansDevanagari-VF.ttf`, `NotoSansThai-Regular.ttf`, `…UI-…` for the UI variants).
     */
    private fun systemFonts(system: WritingSystem): List<Font> {
        val names = systemFontNames
        val stem = system.fileStem
        val regular = listOf("$stem-Regular.ttf", "$stem-VF.ttf", "${stem}UI-Regular.ttf", "${stem}UI-VF.ttf", "$stem-Regular.otf")
            .firstOrNull { it in names }
            ?: names.firstOrNull { it.startsWith("$stem-") && (it.endsWith(".ttf") || it.endsWith(".otf")) }
            ?: return emptyList()
        val fonts = mutableListOf(systemFont(system, 400, regular))
        val bold = regular.replace("-Regular.", "-Bold.")
        if (bold != regular && bold in names) fonts += systemFont(system, 700, bold)
        return fonts
    }

    private fun systemFont(system: WritingSystem, weight: Int, name: String) =
        Font(system.notoFamily, weight, "system:$name") { File(systemFontsDir, name).inputStream() }

    /** Regular and bold from the Google Fonts provider; blocks while Play services downloads a font it hasn't cached. */
    @androidx.annotation.VisibleForTesting
    internal fun downloadedFonts(system: WritingSystem): List<Font> = listOf(400, 700).mapNotNull { weight ->
        val request = FontRequest(PROVIDER_AUTHORITY, PROVIDER_PACKAGE, "name=${system.notoFamily}&weight=$weight", R.array.com_google_android_gms_fonts_certs)
        val result = try { FontsContractCompat.fetchFonts(context, null, request) } catch (error: Exception) {
            if (error is java.util.concurrent.CancellationException) throw error
            Log.w(TAG, "Font provider unavailable: ${error.javaClass.simpleName}")
            return@mapNotNull null
        }
        val info = result.fonts.takeIf { result.statusCode == FontsContractCompat.FontFamilyResult.STATUS_OK }
            ?.firstOrNull { it.resultCode == FontsContractCompat.Columns.RESULT_CODE_OK }
            ?: return@mapNotNull null
        Font(system.notoFamily, weight, "downloaded:${system.notoFamily} $weight") {
            context.contentResolver.openInputStream(info.uri) ?: throw java.io.FileNotFoundException(info.uri.toString())
        }
    }.let { fonts -> if (fonts.any { it.weight == 400 }) fonts else emptyList() }

    private fun bundledFonts(system: WritingSystem): List<Font> {
        if (system != WritingSystem.Devanagari) return emptyList()
        return listOf(400 to "Regular", 700 to "Bold").map { (weight, style) ->
            val path = "fonts/${system.fileStem}-$style.ttf"
            Font(system.notoFamily, weight, "bundled:$path") { context.assets.open(path) }
        }
    }

    private val systemFontNames: Set<String> by lazy { systemFontsDir.list()?.toSet().orEmpty() }

    private companion object {
        const val TAG = "OfficeFonts"
        const val SYSTEM_FONTS = "/system/fonts"
        const val PROVIDER_AUTHORITY = "com.google.android.gms.fonts"
        const val PROVIDER_PACKAGE = "com.google.android.gms"
        const val CHUNK = 64 * 1024
        /** Enough for any real deck or document; bounds the scan of a hostile one. */
        const val MAX_SCANNED_CHARS = 64 * 1024 * 1024
    }
}
