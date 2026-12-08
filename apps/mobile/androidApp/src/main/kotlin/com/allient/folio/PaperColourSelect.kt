package com.allient.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.allient.folio.home.PaperColourBook
import com.allient.folio.home.PaperColourField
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
    val menuId = paperMenuId(colour)
    PaperColourField(tag, description, menuId, PaperColourBook(store.read(), { change -> store.update(change) }),
        { initial, onDismiss, onApply -> BrushColorPicker(initial, onDismiss, {}, paper = true, onNamedApply = onApply) }, true, onPick)
}
