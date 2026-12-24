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
)

/** The dark theme: warm-neutral dark greens from the brand ink, the accent kept as it is. Menus and dialogs lift a little with the accent. */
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
    )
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

@Composable
fun FolioTheme(preferences: HomePreferences, content: @Composable () -> Unit) {
    val accent = folioAccent(preferences.accent)
    val dark = folioDark(preferences)
    // Set before the content reads it, so the first frame is already in the right theme; kept in step afterwards.
    remember(dark) { FolioColors.dark = dark }
    SideEffect { if (FolioColors.dark != dark) FolioColors.dark = dark }
    MaterialTheme(colorScheme = folioColorScheme(accent, dark), shapes = folioShapes(preferences.corners), typography = folioTypography()) {
        CompositionLocalProvider(LocalHomeStyle provides homeStyle(preferences, dark), content = content)
    }
}

/** Container for every custom dialog: same shape, colour and elevation as Material dialogs, in the selected style. */
@Composable
fun FolioDialogSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 0.dp, content = content)
}
