package com.allient.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.allient.folio.home.FlatSelect
import com.allient.folio.home.PaperSwatch
import com.allient.folio.home.paperColourChoices
import com.allient.folio.home.paperMenuId

/**
 * The paper colour menu of the editor (the Templates dialog and a canvas's paper panel): presets, the recent custom colours
 * (shared with the New note sheet), and "Custom…" with Folio's colour picker. [colour] is "white", "beige", "dark" or "#RRGGBB";
 * [onPick] gets the same kind of value. A colour picked here is applied at once, so it is remembered as recent at once.
 */
@Composable
internal fun PaperColourSelect(tag: String, description: String, colour: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { PaperColourStore(context) }
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) BrushColorPicker(PagePaper.argb(PagePaper.stored(colour)), { picking = false }, { argb ->
        picking = false
        val picked = PagePaper.fromArgb(argb)
        store.pushRecent(picked)
        onPick(paperMenuId(picked))
    }, paper = true)
    val menuId = paperMenuId(colour)
    FlatSelect(tag, description, paperColourChoices(store.read().recents, menuId), menuId, { id -> if (id == "custom") picking = true else onPick(id) }, { PaperSwatch(menuId) })
}
