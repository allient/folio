package com.allient.folio

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every interface colour is a token of [FolioColors], so the light and the dark theme are both right (issue #51). This reads the
 * source: a colour written in a screen, a token kept in a file-level value (it would stay in the theme the app started in) or a
 * Material scheme built outside `FolioTheme` fails here, before anybody sees it in the other theme.
 */
class InterfaceColourTest {
    private val roots = listOf("src/commonMain/kotlin/com/allient/folio", "../androidApp/src/main/kotlin/com/allient/folio").map(::File)
    private val sources = roots.flatMap { root -> root.walkTopDown().filter { it.extension == "kt" } }.also { check(it.size > 100) { "run from the shared module" } }

    /** Colours that are not the interface's: the palette itself, the person's page and ink, and things to choose from. How many lines each file may have. */
    private val allowed = mapOf(
        "FolioColors.kt" to Int.MAX_VALUE, "DarkBackground.kt" to Int.MAX_VALUE, "FolioTheme.kt" to Int.MAX_VALUE, "FolioBrand.kt" to Int.MAX_VALUE, // the palette
        "WhatsNewArt.kt" to Int.MAX_VALUE, // its illustration, the same in both themes
        "CoverTools.kt" to Int.MAX_VALUE, "CoverArtFields.kt" to Int.MAX_VALUE, "CoverArtProfessions.kt" to Int.MAX_VALUE, "CoverArtScience.kt" to Int.MAX_VALUE,
        "CoverArt.kt" to Int.MAX_VALUE, // the notebook covers, the same in both themes
        "DeskObjects.kt" to Int.MAX_VALUE, "BookCover.kt" to 1, "PenArt.kt" to Int.MAX_VALUE, // cloth, paper and pens: drawn objects, the same in both themes
        "FolioIcons.kt" to 2, "FolioFilledIcons.kt" to 1, // an icon's paths, tinted where they are drawn
        "ReviewScreen.kt" to 1, // a cover on the page that is not the one asked
        "GlassBar.kt" to 3, // the light and the shadow on the glass
        "FolioLoading.kt" to 2, // the pen that paints the mark
        "HomeModels.kt" to 8, // the accent presets
        "FolderEditorDialog.kt" to 4, // the folder drawing
        "NotebookHome.kt" to 4, // small drawings of a page
        "BrushColorPicker.kt" to 9, "DrawingToolsUi.kt" to 1, "InkColourStore.kt" to 1, // choosing a colour
        "LaserPointer.kt" to 1, // the light of the laser
        "ReaderActivity.kt" to 1, // the end of a PDF page, by the page's own theme
        "ReaderContentsUi.kt" to 1, // an icon's path, tinted where it is drawn
    )

    private fun lines(pattern: Regex) = sources.flatMap { file -> file.readLines().mapIndexedNotNull { i, line -> if (pattern.containsMatchIn(line)) Triple(file.name, i + 1, line.trim()) else null } }

    @Test
    fun screensUseTheTokens() {
        val written = lines(Regex("""\bColor\(0x|(?<!graphics\.)\bColor\.(White|Black|Gray|LightGray|DarkGray|Red|Green|Blue|Yellow)\b|compose\.ui\.graphics\.Color\.(White|Black|\w*Gray)\b"""))
            // android.graphics.Color.WHITE and the like paint pages and pictures.
            .groupBy { it.first }
        val extra = written.filter { (file, found) -> found.size > (allowed[file] ?: 0) }
        assertTrue(extra.isEmpty(), "Use a FolioColors token (docs/architecture/theming.md):\n" + extra.values.flatten().joinToString("\n") { "${it.first}:${it.second} ${it.third.take(140)}" })
        val loose = allowed.filter { (file, count) -> count != Int.MAX_VALUE && count > (written[file]?.size ?: 0) }.keys
        assertEquals(emptySet(), loose, "Fewer colours than allowed: lower the number")
    }

    @Test
    fun tokensAreNotKeptInValues() {
        val kept = lines(Regex("""^(private |internal )?val \w+(: ?\w+)? = .*(FolioColors\.[A-Z]|FolioBrand\.(Ink|Cream|Paper|Muted|Hairline|Surface|Line|SageSoft)|\bChrome(Ink|Muted|Line)\b|\bHome(Ink|Muted|Line|Hairline|Background)\b)"""))
        assertTrue(kept.isEmpty(), "Make it a getter:\n" + kept.joinToString("\n") { "${it.first}:${it.second} ${it.third}" })
    }

    @Test
    fun onlyFolioThemeBuildsAScheme() {
        val built = lines(Regex("""\b(light|dark)ColorScheme\(""")).filter { it.first != "FolioTheme.kt" }
        assertTrue(built.isEmpty(), built.joinToString("\n") { "${it.first}:${it.second}" })
    }
}
