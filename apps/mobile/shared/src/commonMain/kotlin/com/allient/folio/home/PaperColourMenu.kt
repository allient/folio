package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.allient.folio.NewNoteMemory
import com.allient.folio.PagePaper
import com.allient.folio.paperColourName
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Opens the host's colour picker for [initial] (an ARGB colour); [onApply] gets the chosen one and the name typed for it (empty when none). */
typealias ColourPicker = @Composable (initial: Int, onDismiss: () -> Unit, onApply: (argb: Int, name: String) -> Unit) -> Unit

/** The saved custom colours and how to change them; [change] applies a transform to the one shared memory, so no change made elsewhere meanwhile is lost. */
class PaperColourBook(val memory: NewNoteMemory = NewNoteMemory(), val change: ((NewNoteMemory) -> NewNoteMemory) -> Unit = {})

/** The menu id of a stored paper colour: "white" for none, else the stored value. */
fun paperMenuId(stored: String): String = PagePaper.stored(stored).ifEmpty { "white" }

/** A round swatch of the colour with this menu id or stored value. */
@Composable
fun PaperSwatch(id: String, size: Int = 20) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(PagePaper.argb(PagePaper.stored(id)))).border(1.dp, HomeLine, CircleShape))
}

/**
 * The entries of every paper colour menu: White, Beige, Dark gray and the other presets, then the saved custom colours (named
 * ones first, labelled with their name), then [current] when it is a custom colour that is not saved (labelled with its hex, so
 * the check has a row and it can be saved), then "Custom…" (id `custom`). Presets have no ⋯ menu; saved colours offer Rename and
 * Delete, an unsaved current one offers Save colour.
 */
@Composable
fun paperColourChoices(memory: NewNoteMemory, current: String, onRename: (String) -> Unit = {}, onDelete: (String) -> Unit = {}, onSave: (String) -> Unit = {}): List<Choice> {
    val now = PagePaper.stored(current).takeIf { PagePaper.isHex(it) && PagePaper.presets.none { p -> p.id == it } && it !in memory.recents }
    val rename = stringResource(Res.string.paper_colour_rename); val delete = stringResource(Res.string.paper_colour_delete); val save = stringResource(Res.string.paper_colour_save)
    @Composable fun moreFor(hex: String) = stringResource(Res.string.paper_colour_more, memory.nameOf(hex))
    return PagePaper.presets.map { Choice(it.id, paperColourName(it.id), leading = { PaperSwatch(it.id) }) } +
        listOfNotNull(now).map { hex -> Choice(hex, hex, leading = { PaperSwatch(hex) }, actions = listOf(ChoiceAction("paper-colour-save", save) { onSave(hex) }), actionsLabel = moreFor(hex)) } +
        memory.saved.map { hex -> Choice(hex, memory.nameOf(hex), leading = { PaperSwatch(hex) },
            actions = listOf(ChoiceAction("paper-colour-rename", rename) { onRename(hex) }, ChoiceAction("paper-colour-delete", delete) { onDelete(hex) }), actionsLabel = moreFor(hex)) } +
        Choice("custom", stringResource(Res.string.paper_custom), leading = { Icon(Lucide.Palette, null, Modifier.size(20.dp), tint = HomeMuted) })
}

/**
 * A paper colour dropdown with everything about custom colours: the saved list with Rename / Delete per row, Save colour for a
 * colour the page has but the list lacks, the host's picker behind "Custom…" (with an optional name) and the rename and delete
 * dialogs. [colour] is the menu id ("white", "beige", "dark" or "#RRGGBB"); [onPick] gets the same kind of id. With [rememberPicked]
 * a colour made in the picker is saved at once (the editor applies it at once); otherwise it is saved only when it gets a name,
 * because the New note sheets save the colour when the note is made.
 */
@Composable
fun PaperColourField(tag: String, description: String, colour: String, book: PaperColourBook, picker: ColourPicker?, rememberPicked: Boolean, onPick: (String) -> Unit) {
    var picking by rememberSaveable(tag) { mutableStateOf(false) }
    var renaming by rememberSaveable(tag) { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable(tag) { mutableStateOf<String?>(null) }
    val memory = book.memory
    if (picking && picker != null) picker(PagePaper.argb(PagePaper.stored(colour)), { picking = false }) { argb, name ->
        picking = false
        val picked = PagePaper.fromArgb(argb)
        if (rememberPicked || name.isNotBlank()) book.change { m -> m.withRecent(picked).let { if (name.isBlank()) it else it.rename(picked, name) } }
        onPick(paperMenuId(picked))
    }
    renaming?.let { hex -> RenameColourDialog(hex, memory.names[hex].orEmpty(), { renaming = null }) { name -> renaming = null; book.change { it.rename(hex, name) } } }
    deleting?.let { hex -> DeleteColourDialog(memory.nameOf(hex), { deleting = null }) { deleting = null; book.change { it.delete(hex) } } }
    val choices = paperColourChoices(memory, colour, onRename = { renaming = it },
        onDelete = { hex -> if (hex in memory.names) deleting = hex else book.change { it.delete(hex) } },
        onSave = { hex -> book.change { it.withRecent(hex) }; renaming = hex })
    FlatSelect(tag, description, choices.filter { picker != null || it.id != "custom" }, colour, { id -> if (id == "custom") picking = true else onPick(id) }, { PaperSwatch(colour) })
}

@Composable
private fun RenameColourDialog(hex: String, start: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable(hex) { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(Res.string.paper_colour_rename)) },
        text = {
            OutlinedTextField(name, { name = it.replace('\n', ' ').take(NewNoteMemory.MAX_NAME) }, singleLine = true,
                label = { Text(stringResource(Res.string.paper_colour_name)) }, placeholder = { Text(hex) }, supportingText = { Text(stringResource(Res.string.paper_colour_name_hint)) },
                leadingIcon = { PaperSwatch(hex) }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone(name) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("paper-colour-name-field"))
        },
        confirmButton = { TextButton({ onDone(name) }, Modifier.testTag("paper-colour-name-done")) { Text(stringResource(Res.string.paper_colour_done)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.paper_colour_cancel)) } })
}

@Composable
private fun DeleteColourDialog(label: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(Res.string.paper_colour_delete_title, label)) }, text = { Text(stringResource(Res.string.paper_colour_delete_detail)) },
        confirmButton = { TextButton(onConfirm, Modifier.testTag("paper-colour-delete-confirm")) { Text(stringResource(Res.string.paper_colour_delete)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.paper_colour_cancel)) } })
}
