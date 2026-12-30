package com.allient.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * The one place that defines the colours of Folio's interface, light and dark side by side. A screen never writes a
 * chrome colour of its own: it reads a token from here (or `MaterialTheme.colorScheme`, which [folioColorScheme] builds
 * from the same tokens), so the Theme preference (System, Light, Dark) reaches everything at once.
 *
 * Each token is a getter that reads [dark], which is Compose state: composition and draw code that read a token are
 * redrawn when the theme changes. [FolioTheme] sets [dark] from the Theme preference and the device setting.
 *
 * What does NOT turn dark: page paper, templates, ink and brush colours, picture content, exports and thumbnails of a
 * page (the person's work stays as made); only the chrome around the page changes. Those colours stay where they are
 * (`PaperTemplates`, `PagePaper`, `BrushStyle`…), never here.
 *
 * To add a colour: add a token below with both values, use it, and never a literal `Color(0xFF…)` or `Color.White`
 * for a surface or text in a screen. See `docs/architecture/theming.md`.
 */
object FolioColors {
    /** True while the dark theme is showing. */
    var dark by mutableStateOf(false)

    /** The dark theme's background ([DarkBackground]). [FolioTheme] sets it with [dark]. */
    var darkBackground by mutableStateOf(DarkBackground.Folio)

    private fun pick(light: Long, dark: Long) = Color(if (this.dark) dark else light)

    /** A surface or line: [dark] on Folio's own background, and on another one the same [step] towards white (or, below 0, black). */
    private fun rise(light: Long, dark: Long, step: Float): Color {
        if (!this.dark || darkBackground == DarkBackground.Folio) return pick(light, dark)
        // On black the same steps can hardly be told apart, so they grow as the background gets darker.
        val brightest = maxOf(darkBackground.red, darkBackground.green, darkBackground.blue)
        val more = 1f + .8f * (1f - brightest / .1f).coerceIn(0f, 1f)
        // Nothing is darker than black: there, what lies below the background rises instead.
        if (step < 0f) return if (brightest < .04f) lerp(darkBackground, Color.White, .11f) else lerp(darkBackground, Color.Black, -step)
        return lerp(darkBackground, Color.White, step * more)
    }

    // Only paper is white. Everything around it is one neutral grey desk (charcoal in the dark theme), so pages, covers and
    // pens carry the colour. The accent is lifted a little in the dark theme so sage reads on it.

    // ---- Surfaces
    /** Screen background (the library, preferences, the area behind sheets). */
    val Background: Color get() = rise(0xFFECEEEF, 0xFF17191B, 0f)
    /** The page of a tab on a wide screen, set into the [Background] that the rail and the header share. Not quite white: paper has to stand out on it. */
    val Sheet: Color get() = rise(0xFFF8F9FA, 0xFF1F2225, 0.034f)
    /** Sidebar and navigation backgrounds. */
    val Sidebar: Color get() = rise(0xFFECEEEF, 0xFF17191B, 0f)
    /** Cards, sheets, dialogs, panels, menus: white in the light theme, a lighter charcoal in the dark one. */
    val Surface: Color get() = rise(0xFFFFFFFF, 0xFF232629, .052f)
    /** A panel one step above [Surface] (a field, a chip, a pressed row). */
    val SurfaceRaised: Color get() = rise(0xFFF3F4F5, 0xFF2B2E31, 0.086f)
    /** The tile behind a folder, book or template thumbnail. */
    val Tile: Color get() = rise(0xFFDEE2E4, 0xFF2B2E31, 0.086f)
    /** Tint of the accent used for selected rows and soft buttons when the preset's own tint is not at hand. */
    val AccentSoft: Color get() = if (dark && darkBackground != DarkBackground.Folio) lerp(Surface, Color(0xFF2F7A68), .28f) else pick(0xFFE3EFEA, 0xFF213B35)
    /** The grey desk around a notebook page (the page itself is never this). */
    val Desk: Color get() = rise(0xFFECEEEF, 0xFF17191B, 0f)

    /** A chosen row or a pressed key set into the desk. */
    val Well: Color get() = rise(0xFFDDE1E2, 0xFF0F1112, -0.35f)
    /** The marker yellow that means "you are here": the page a book is open at, the minute a session is in. Paper, so the same in both themes. */
    val Marker = Color(0xFFFFD43B)
    val OnMarker = Color(0xFF1E2B28)

    // ---- Text and icons
    val Ink: Color get() = pick(0xFF1E2B28, 0xFFF0F1F1)
    val Muted: Color get() = pick(0xFF505A5C, 0xFFA9AFB2)
    /** Secondary text and icons in the editor and reader chrome. */
    val ChromeMuted: Color get() = pick(0xFF5F696B, 0xFFA9AFB2)
    /** Text and icons on the accent colour (and on the other strong fills: [SageStrong], [DangerStrong]). */
    val OnAccent: Color get() = Color.White
    /** Text and icons of a control that cannot be used now. */
    val Disabled: Color get() = pick(0xFFC2C7C9, 0xFF646A6E)
    /** The outline of the pen glyphs. */
    val ToolEdge: Color get() = pick(0xFF303432, 0xFFF0F1F1)
    /** The canvas holder the pens stand in: its top, its front, its holes and its edge. */
    val HolderTop: Color get() = rise(0xFFF8F9F9, 0xFF43484C, 0.19f)
    val HolderFront: Color get() = rise(0xFFE6E9EA, 0xFF33373A, 0.12f)
    val HolderHole: Color get() = rise(0xFFAEB6B9, 0xFF121415, -0.2f)
    val HolderEdge: Color get() = rise(0xFFC9CFD1, 0xFF565C60, 0.27f)

    // ---- Lines
    val Hairline: Color get() = rise(0xFFDADEE0, 0xFF33373A, 0.12f)
    /** Borders stronger than [Hairline]. */
    val Line: Color get() = rise(0xFFBFC6C8, 0xFF4A4F53, 0.22f)
    /** Dividers and outlines in the editor and reader chrome. */
    val ChromeLine: Color get() = rise(0xFFDADEE0, 0xFF33373A, 0.12f)

    /** The thin ring that shows where a colour swatch ends. */
    val SwatchLine: Color get() = pick(0xFF9A9AA0, 0xFF868C90)
    /** The ring of the chosen colour swatch: blue, so it is told from any ink. */
    val SwatchChosen: Color get() = pick(0xFF1976D2, 0xFF7DB6F2)
    /** The frame of a page on the desk, and the darker one of Page boundary line. */
    val PageFrame: Color get() = rise(0xFFBFC6C8, 0xFF4A4F53, 0.22f)
    val PageFrameStrong: Color get() = pick(0xFF8E8E8E, 0xFF868C90)

    // ---- Accent
    /** The accent preset's colour as it is shown: in the dark theme lifted to the same brightness as Sage, so each reads on dark surfaces and white still reads on it. */
    fun accent(base: Color): Color {
        if (!dark) return base
        var step = 0
        while (step < 12 && lerp(base, Color.White, step * .05f).luminance() < .25f) step++
        return lerp(base, Color.White, step * .05f)
    }
    /** Sage for chrome that is not tied to the chosen accent (selected checks, the add-page arrow). */
    val Sage: Color get() = if (dark) Color(0xFF4F9A86) else Color(0xFF2F7A68)
    /** Darker sage for primary buttons in the editor chrome. */
    val SageStrong: Color get() = if (dark) Color(0xFF3F8F7A) else Color(0xFF287463)

    /** Sage as small text on a surface or on [AccentSoft]: darker than [Sage] in the light theme, lighter in the dark one. */
    val SageText: Color get() = pick(0xFF245B50, 0xFF8CCBB8)
    /** The sage action on a bar filled with [Ink] (the update bar), whose colour turns over with the theme. */
    val OnInkAccent: Color get() = pick(0xFFC7E3D8, 0xFF245B50)

    // ---- Status
    /** The fill of a button that deletes; its text is [OnAccent]. */
    val DangerStrong: Color get() = pick(0xFFB3261E, 0xFFB83A32)
    /** The microphone and progress line of a recording. */
    val Recording: Color get() = pick(0xFF9F3030, 0xFFF0736A)
    /** The dots of the backup and sync panels: something to look at, and switched off. */
    val Attention: Color get() = pick(0xFFC9803A, 0xFFE0A060)
    val Idle: Color get() = pick(0xFFB5B9BB, 0xFF747A7E)
    /** The star of a favourite and the soft fill behind it. */
    val FavouriteSoft: Color get() = pick(0xFFFFF3CC, 0xFF4A3F1A)
    val Danger: Color get() = pick(0xFFB3261E, 0xFFF2B8B5)
    /** The dot beside “Connected” and “Disconnected”. Never alone: the word says it too. */
    val Online: Color get() = pick(0xFF1E8E3E, 0xFF5BC27A)
    val Offline: Color get() = pick(0xFFC5221F, 0xFFF0736A)
    /** Error banners. */
    val DangerContainer: Color get() = pick(0xFFFCEAE7, 0xFF402725)
    val OnDangerContainer: Color get() = pick(0xFF8A2A1D, 0xFFF2B8B5)
    /** Notices that warn without being errors. */
    val WarningContainer: Color get() = pick(0xFFFFF4D6, 0xFF3B3419)

    // ---- The same in both themes, because of what they lie on
    /** White paper: behind a page, a page picture or a template while it is drawn as a page. */
    val Page = Color.White
    /** Text and icons on [Page] (a check on a pastel swatch, the + of a colour wheel). */
    val OnPage = Color(0xFF1E2B28)
    /** The light sheet the table preview is drawn on: its lines are the ones the page will get. */
    val PagePreview = Color(0xFFF4F4F6)
    /** Lines over the edges of a page. */
    val PageEdge = Color(0xFFB9BFBB)
    /** The dark room around a picture that is being cropped, and what is written there. */
    val Stage = Color.Black
    val OnStage = Color.White
    /** What dims the screen behind a drawer; use it with an alpha. */
    val Scrim = Color.Black
    /** The knob of a slider or switch. */
    val Knob = Color.White
    /** The fast-scroll handle, seen on white and on dark pages alike. */
    val ScrollHandle = Color(0xFF1E2B28)
    val Favourite = Color(0xFFF2C94C)
    /** The ring of "any other colour". */
    val ColourWheel = listOf(0xFFE53935, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA, 0xFFE53935).map { Color(it) }
    /** Selection frames and handles on a page: readable on white paper and on dark paper alike, so it does not change. */
    val Selection = Color(0xFF376CB1)
}
