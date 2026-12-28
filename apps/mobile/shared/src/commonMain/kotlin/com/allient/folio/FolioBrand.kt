package com.allient.folio

import androidx.compose.foundation.Image
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import knotes.shared.generated.resources.Res
import knotes.shared.generated.resources.allient_logo
import knotes.shared.generated.resources.folio_icon_primary
import knotes.shared.generated.resources.folio_symbol
import knotes.shared.generated.resources.geist_bold
import knotes.shared.generated.resources.geist_medium
import knotes.shared.generated.resources.geist_regular
import knotes.shared.generated.resources.geist_semibold
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource

/**
 * Folio brand kit v1.0 (packages/brand): the fixed brand colours, type and marks. The chrome colours the older code
 * reads from here follow the theme: they are [FolioColors] under their brand names, kept so existing code does not change.
 */
object FolioBrand {
    val Sage = Color(0xFF2F7A68)
    val FoldMint = Color(0xFFC7E3D8)
    /** The "Made at Allient" badge, light in both themes as in the README: its logo is dark. */
    val BadgeLabel = Color(0xFFE4E7EB)
    val BadgeText = Color(0xFF4B5563)
    val BadgeLogo = Color(0xFFF3F4F6)
    val Ink: Color get() = FolioColors.Ink
    val Cream: Color get() = FolioColors.Sidebar
    val SageSoft: Color get() = FolioColors.AccentSoft
    /** Lighter cream for large app backgrounds, so white paper and cards still stand out. */
    val Paper: Color get() = FolioColors.Background
    val Muted: Color get() = FolioColors.Muted
    val Hairline: Color get() = FolioColors.Hairline
    val Surface: Color get() = FolioColors.Surface
    val Line: Color get() = FolioColors.Line
}

/** Geist (SIL Open Font License, composeResources/files/geist-OFL.txt). */
@Composable
fun folioFontFamily(): FontFamily = FontFamily(
    Font(Res.font.geist_regular, FontWeight.Normal),
    Font(Res.font.geist_medium, FontWeight.Medium),
    Font(Res.font.geist_semibold, FontWeight.SemiBold),
    Font(Res.font.geist_bold, FontWeight.Bold),
)

@Composable
fun folioTypography(): Typography {
    val family = folioFontFamily()
    return remember(family) {
        val base = Typography()
        // Material spaces its small text for Roboto; Geist is drawn to sit closer, so it keeps its own spacing.
        fun TextStyle.geist() = copy(fontFamily = family, letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified)
        Typography(
            displayLarge = base.displayLarge.geist(), displayMedium = base.displayMedium.geist(), displaySmall = base.displaySmall.geist(),
            headlineLarge = base.headlineLarge.geist(), headlineMedium = base.headlineMedium.geist(), headlineSmall = base.headlineSmall.geist(),
            titleLarge = base.titleLarge.geist(), titleMedium = base.titleMedium.geist(), titleSmall = base.titleSmall.geist(),
            bodyLarge = base.bodyLarge.geist(), bodyMedium = base.bodyMedium.geist(), bodySmall = base.bodySmall.geist(),
            labelLarge = base.labelLarge.geist(), labelMedium = base.labelMedium.geist(), labelSmall = base.labelSmall.geist(),
        )
    }
}

/** The «F.» symbol alone. Its box is 325:364. */
@Composable
fun FolioSymbol(modifier: Modifier = Modifier, color: Color = FolioBrand.Sage) =
    Image(painterResource(Res.drawable.folio_symbol), "Folio", modifier, colorFilter = ColorFilter.tint(color))

/** Primary app icon: sage F on cream paper with the folded corner. Use 64 dp or larger so the fold reads. */
@Composable
fun FolioIcon(modifier: Modifier = Modifier) = Image(painterResource(Res.drawable.folio_icon_primary), "Folio", modifier)

/** Allient wordmark (the company that maintains Folio), as shown in About. */
@Composable
fun AllientLogo(modifier: Modifier = Modifier) = Image(painterResource(Res.drawable.allient_logo), "Allient", modifier)
