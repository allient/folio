package com.allient.folio

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.allient.folio.home.AccentPreset
import com.allient.folio.home.AccentPresets
import com.allient.folio.home.HomePreferences
import com.allient.folio.home.LocalHomeStyle
import com.allient.folio.home.homeStyle

/**
 * The one place that turns the user's Preferences (accent colour and corner style) into the app's Material theme,
 * so every screen, dialog, sheet and menu follows the selected style. Screens read `MaterialTheme.colorScheme`
 * and `MaterialTheme.shapes`; they never hardcode the accent.
 */
fun folioAccent(id: String): AccentPreset = AccentPresets.firstOrNull { it.id == id } ?: AccentPresets.first()

fun folioColorScheme(accent: AccentPreset, dark: Boolean = false): ColorScheme = if (dark) folioDarkColorScheme(accent) else lightColorScheme(
    primary = accent.primary, onPrimary = Color.White, primaryContainer = accent.soft, onPrimaryContainer = FolioColors.Ink,
    secondary = FolioColors.Ink, onSecondary = Color.White, secondaryContainer = accent.soft, onSecondaryContainer = FolioColors.Ink,
    tertiary = accent.primary,
    background = FolioColors.Background, onBackground = FolioColors.Ink, surface = FolioColors.Surface, onSurface = FolioColors.Ink,
    surfaceVariant = FolioColors.SurfaceRaised, onSurfaceVariant = FolioColors.Muted, outline = FolioColors.Line, outlineVariant = FolioColors.Hairline,
    inverseSurface = FolioColors.Ink, inverseOnSurface = FolioColors.Surface,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = FolioColors.Surface, surfaceContainerLow = FolioColors.Background,
    // Menus, dialogs and sheets are plain surfaces: colour is kept for what is chosen, not for what lies underneath.
    surfaceContainer = FolioColors.Surface,
    surfaceContainerHigh = FolioColors.Surface,
    surfaceContainerHighest = FolioColors.Tile,
).withFolioRoles(accent.soft)

/** The roles both themes fill the same way. Every role is set: one left out is Material's own purple, in either theme. */
private fun ColorScheme.withFolioRoles(soft: Color) = copy(
    onTertiary = Color.White, tertiaryContainer = soft, onTertiaryContainer = FolioColors.Ink,
    surfaceVariant = FolioColors.SurfaceRaised, surfaceBright = FolioColors.Surface, surfaceDim = FolioColors.Desk,
    inverseSurface = FolioColors.Ink, inverseOnSurface = FolioColors.Background, inversePrimary = FolioColors.OnInkAccent,
    error = FolioColors.Danger, onError = if (FolioColors.dark) FolioColors.Background else Color.White,
    errorContainer = FolioColors.DangerContainer, onErrorContainer = FolioColors.OnDangerContainer, scrim = FolioColors.Scrim,
)

/** The dark theme: charcoal surfaces, the accent lifted so it reads. Menus and dialogs lie a step above the cards. */
private fun folioDarkColorScheme(accent: AccentPreset): ColorScheme {
    val surface = FolioColors.Surface
    val soft = lerp(surface, accent.primary, .28f)
    val primary = FolioColors.accent(accent.primary)
    return darkColorScheme(
        primary = primary, onPrimary = Color.White, primaryContainer = soft, onPrimaryContainer = FolioColors.Ink,
        secondary = FolioColors.Ink, onSecondary = FolioColors.Background, secondaryContainer = soft, onSecondaryContainer = FolioColors.Ink,
        tertiary = primary,
        background = FolioColors.Background, onBackground = FolioColors.Ink, surface = surface, onSurface = FolioColors.Ink,
        surfaceVariant = FolioColors.SurfaceRaised, onSurfaceVariant = FolioColors.Muted, outline = FolioColors.Line, outlineVariant = FolioColors.Hairline,
        inverseSurface = FolioColors.Ink, inverseOnSurface = FolioColors.Surface,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = FolioColors.Background, surfaceContainerLow = surface,
        surfaceContainer = FolioColors.SurfaceRaised,
        surfaceContainerHigh = FolioColors.SurfaceRaised,
        surfaceContainerHighest = soft,
    ).withFolioRoles(soft)
}

/** Whether the theme in [preferences] is dark right now: "dark", or "system" with the device in dark mode. */
@Composable
fun folioDark(preferences: HomePreferences): Boolean = when (preferences.theme) {
    "dark" -> true
    "light" -> false
    else -> isSystemInDarkTheme()
}

fun folioShapes(corners: String): Shapes = when (corners) {
    "sharp" -> Shapes(RoundedCornerShape(2.dp), RoundedCornerShape(3.dp), RoundedCornerShape(4.dp), RoundedCornerShape(6.dp), RoundedCornerShape(6.dp))
    "soft" -> Shapes(RoundedCornerShape(12.dp), RoundedCornerShape(18.dp), RoundedCornerShape(24.dp), RoundedCornerShape(30.dp), RoundedCornerShape(34.dp))
    else -> Shapes(RoundedCornerShape(14.dp), RoundedCornerShape(12.dp), RoundedCornerShape(16.dp), RoundedCornerShape(24.dp), RoundedCornerShape(28.dp))
}

/**
 * The theme of everything Folio shows. An activity calls it once, around its whole content: a dialog composed outside it gets
 * Material's own light colours under Folio's text (issue #51). [dark] is for a screen that can be dark on its own (the reader,
 * with a dark book) and [scheme] for one that changes a few roles; neither builds a scheme from scratch.
 */
@Composable
fun FolioTheme(preferences: HomePreferences, dark: Boolean = folioDark(preferences), scheme: ColorScheme.() -> ColorScheme = { this }, content: @Composable () -> Unit) {
    val accent = folioAccent(preferences.accent)
    // Set before the content reads it, so the first frame is already in the right theme; kept in step afterwards, but only by
    // the screen in front: the colours are one for the whole app, and two screens with different themes (the library under a
    // dark book) kept changing them back and forth, which showed as flashes of the other theme.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val inFront = lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
    val background = DarkBackground.colour(preferences.darkBackground)
    remember(dark) { FolioColors.dark = dark }
    // The background comes from the one preference, so every screen agrees on it.
    remember(background) { FolioColors.darkBackground = background }
    SideEffect { if (inFront && lifecycle.currentState == Lifecycle.State.RESUMED && FolioColors.dark != dark) FolioColors.dark = dark }
    SideEffect { if (inFront && FolioColors.darkBackground != background) FolioColors.darkBackground = background }
    MaterialTheme(colorScheme = folioColorScheme(accent, dark).scheme(), shapes = folioShapes(preferences.corners), typography = folioTypography()) {
        CompositionLocalProvider(LocalHomeStyle provides homeStyle(preferences, dark)) { PenReach(content = content) }
    }
}

/** Container for every custom dialog: same shape, colour and elevation as Material dialogs, in the selected style. */
@Composable
fun FolioDialogSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // The text colour is named: Material finds it by the background's value, which in the dark theme is also surfaceVariant's, and took the muted one.
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, tonalElevation = 0.dp) { PenReach(Modifier.penPressureFilter(), content) }
}
