package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.allient.folio.PagePaper
import com.allient.folio.paperColourName
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Opens the host's colour picker for [initial] (an ARGB colour); [onApply] gets the chosen one. */
typealias ColourPicker = @Composable (initial: Int, onDismiss: () -> Unit, onApply: (Int) -> Unit) -> Unit

/** The menu id of a stored paper colour: "white" for none, else the stored value. */
fun paperMenuId(stored: String): String = PagePaper.stored(stored).ifEmpty { "white" }

/** A round swatch of the colour with this menu id or stored value. */
@Composable
fun PaperSwatch(id: String, size: Int = 20) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(PagePaper.argb(PagePaper.stored(id)))).border(1.dp, HomeLine, CircleShape))
}

/**
 * The entries of every paper colour menu: White, Beige, Dark gray and the other presets, then the custom colours used lately
 * (and [current] when it is a custom colour not among them, so the check always has somewhere to be), then "Custom…" (id `custom`).
 */
@Composable
fun paperColourChoices(recents: List<String>, current: String): List<Choice> {
    val now = PagePaper.stored(current).takeIf { PagePaper.isHex(it) && PagePaper.presets.none { p -> p.id == it } }
    val custom = (listOfNotNull(now) + recents).distinct()
    return PagePaper.presets.map { Choice(it.id, paperColourName(it.id), leading = { PaperSwatch(it.id) }) } +
        custom.map { hex -> Choice(hex, hex, leading = { PaperSwatch(hex) }) } +
        Choice("custom", stringResource(Res.string.paper_custom), leading = { Icon(Lucide.Palette, null, Modifier.size(20.dp), tint = HomeMuted) })
}
