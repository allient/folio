package com.allient.folio.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.allient.folio.AppLanguages
import com.allient.folio.FolioColors
import com.allient.folio.LucideGlyph
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.language
import com.allient.folio.desktop.resources.theme_system
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import org.jetbrains.compose.resources.stringResource

/** What can be picked: "" for the computer's language, then each one Folio speaks in its own name. */
@Composable
internal fun languageChoices(): List<Pair<String, String>> = listOf("" to stringResource(Res.string.theme_system)) + AppLanguages.supported.map { it.tag to it.nativeName }

/** Folio's language: the computer's, or one picked here. */
@Composable
internal fun LanguageButton(state: DesktopState, modifier: Modifier = Modifier) = Box(modifier) {
    var open by remember { mutableStateOf(false) }
    BarButton(Lucide.Languages, stringResource(Res.string.language), "language") { open = true }
    DropdownMenu(open, { open = false }) {
        for ((tag, name) in languageChoices()) {
            DropdownMenuItem({ Text(name, style = type(14)) }, { open = false; state.language = tag },
                Modifier.semantics { selected = tag == state.language }.testTag("language-${tag.ifEmpty { "system" }}"),
                trailingIcon = { if (tag == state.language) LucideGlyph(Lucide.Check, Modifier.size(18.dp), FolioColors.Sage) })
            if (tag.isEmpty()) HorizontalDivider(color = FolioColors.Hairline)
        }
    }
}
