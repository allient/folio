package com.allient.folio.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.theme
import com.allient.folio.desktop.resources.theme_dark
import com.allient.folio.desktop.resources.theme_light
import com.allient.folio.desktop.resources.theme_system
import com.allient.folio.LucideGlyph
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.SunMoon
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The themes, by the names HomePreferences keeps them under. */
internal enum class DesktopTheme(val id: String, val label: StringResource, val icon: ImageVector) {
    System("system", Res.string.theme_system, Lucide.Monitor), Light("light", Res.string.theme_light, Lucide.Sun), Dark("dark", Res.string.theme_dark, Lucide.Moon);
    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: System }
}

/** Light, dark, or as the computer is. */
@Composable
internal fun ThemeButton(state: DesktopState) = Box {
    var open by remember { mutableStateOf(false) }
    BarButton(Lucide.SunMoon, stringResource(Res.string.theme), "theme") { open = true }
    DropdownMenu(open, { open = false }) {
        for (each in DesktopTheme.entries) DropdownMenuItem({ Text(stringResource(each.label), style = type(14)) }, { open = false; state.theme = each },
            Modifier.semantics { selected = each == state.theme }.testTag("theme-${each.id}"),
            leadingIcon = { LucideGlyph(each.icon, Modifier.size(18.dp), FolioColors.Muted) },
            trailingIcon = { if (each == state.theme) LucideGlyph(Lucide.Check, Modifier.size(18.dp), FolioColors.Sage) })
    }
}
