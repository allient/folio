package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/** Cards whose name and colours can be edited (issue #40); a date has its own editor. */
internal val NamedCards = listOf("link-note", "link-web", "link-file", "audio")

private val CardFills = listOf(CardColours.PAPER) + StickyColors.take(5) + 0xFF1E2B28.toInt()
private val CardInks = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF1F4E8C.toInt(), 0xFF287463.toInt(), 0xFFA6392B.toInt(), 0xFF6A3E8E.toInt())

/** What a card is called before anyone renames it: the site, the notebook or the file it opens. */
internal fun cardDefaultName(card: InkText, notebooks: List<Notebook>, attachments: List<NoteAttachment>): String = when (card.kind) {
    "link-web" -> android.net.Uri.parse(card.target).host ?: card.target
    "link-note" -> notebooks.firstOrNull { it.id == card.target }?.title
    else -> attachments.firstOrNull { it.id == card.target }?.name
}?.takeIf { it.isNotBlank() } ?: card.text

/** What a link card can open instead: other notebooks, or the files attached to this one. The one it opens now comes first, even if it is gone. */
internal fun cardTargets(card: InkText, notebook: Notebook, notebooks: List<Notebook>): List<Pair<String, String>> = when (card.kind) {
    "link-note" -> notebooks.filter { it.id != notebook.id && it.deletedAt == 0L }.map { it.id to it.title }
    "link-file" -> notebook.attachments.filter { !it.mimeType.startsWith("audio/") || it.id == card.target }.map { it.id to it.name }
    else -> emptyList()
}.sortedByDescending { it.first == card.target }

/**
 * The name, what it opens and the colours of a link, file or recording card. The name is typed on the card itself, drawn in its colours, so it is
 * also the preview. Nothing changes on the page before Save, which makes one undo step; an empty name goes back to what the card
 * opens, and a name nobody changed follows it when that changes.
 */
@Composable
internal fun CardEditor(card: InkText, notebook: Notebook, notebooks: List<Notebook>, onSave: (InkText) -> Unit) {
    var name by rememberSaveable(card.id) { mutableStateOf(card.text) }
    var fill by rememberSaveable(card.id) { mutableIntStateOf(card.fill) }
    var color by rememberSaveable(card.id) { mutableIntStateOf(card.color) }
    var target by rememberSaveable(card.id) { mutableStateOf(card.target) }
    var picking by remember { mutableStateOf("") }
    val web = card.kind == "link-web"
    // An address that was already there is kept as it is, whatever it looks like.
    val address = if (!web || target == card.target) target else webAddress(target)
    val draft = card.copy(text = name, target = address ?: card.target, fill = fill, color = color)
    fun defaultFor(opened: String) = cardDefaultName(card.copy(target = opened), notebooks, notebook.attachments)
    var defaultName by rememberSaveable(card.id) { mutableStateOf(defaultFor(card.target)) }
    fun open(next: String) {
        target = next
        val opened = if (web) webAddress(next) ?: return else next
        val renamed = defaultFor(opened)
        if (name == defaultName) name = renamed
        defaultName = renamed
    }
    val paper = CardColours.paper(draft)
    val ink = CardColours.ink(draft)
    val shape = RoundedCornerShape(12.dp)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.tools_name), fontSize = 13.sp, color = ChromeMuted)
        BasicTextField(name, { name = it.replace('\n', ' ') }, Modifier.fillMaxWidth().testTag("card-name"), singleLine = true,
            textStyle = TextStyle(color = Color(ink), fontSize = 18.sp), cursorBrush = SolidColor(Color(ink)),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape).background(Color(paper)).border(1.dp, Color(ink), shape)
                    .padding(horizontal = 16.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (name.isEmpty()) Text(defaultName, color = Color(ink).copy(alpha = .55f), fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            })
        if (web) {
            OutlinedTextField(target, ::open, Modifier.fillMaxWidth().testTag("card-address"), label = { Text(stringResource(R.string.editor_website_url)) }, singleLine = true,
                isError = address == null, supportingText = if (address != null) null else ({ Text(stringResource(R.string.editor_card_address_wrong)) }),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        } else if (card.kind != "audio") {
            CardTarget(cardTargets(card, notebook, notebooks), target, ::open)
        }
        Text(stringResource(R.string.editor_card_background), fontSize = 13.sp, color = ChromeMuted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CardFills.forEach { option ->
                ColorDot(option, paper == option, stringResource(R.string.editor_card_background_named, option.toUInt().toString(16)), diameter = 36) {
                    fill = if (option == CardColours.PAPER) 0 else option
                }
            }
            CustomColorDot(paper, paper !in CardFills, stringResource(R.string.editor_card_custom_background)) { picking = "fill" }
        }
        Text(stringResource(R.string.block_text_color), fontSize = 13.sp, color = ChromeMuted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            // The first one follows the background, so the name can always be read.
            val automatic = color == CardColours.AUTOMATIC
            val readable = CardColours.readable(paper)
            Box(contentAlignment = Alignment.Center) {
                ColorDot(readable, automatic, stringResource(R.string.editor_card_automatic_text), diameter = 36) { color = CardColours.AUTOMATIC }
                Text("A", fontSize = 16.sp, color = Color(CardColours.readable(readable)))
            }
            CardInks.forEach { option ->
                ColorDot(option, !automatic && color == option, stringResource(R.string.block_text_color_named, option.toUInt().toString(16)), diameter = 36) { color = option }
            }
            CustomColorDot(color, !automatic && color !in CardInks, stringResource(R.string.block_text_custom_color)) { picking = "ink" }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button({ onSave(draft.copy(text = name.trim().ifEmpty { defaultName })) }, Modifier.testTag("card-save"), enabled = address != null) { Text(stringResource(R.string.tools_save)) }
        }
    }
    if (picking.isNotEmpty()) BrushColorPicker(if (picking == "fill") paper else ink, onDismiss = { picking = "" }, onApply = { picked ->
        val opaque = picked or 0xFF000000.toInt()
        if (picking == "fill") fill = if (opaque == CardColours.PAPER) 0 else opaque else color = opaque
        picking = ""
    })
}

/** The notebook or file a card opens, and the list to choose another from. */
@Composable
private fun CardTarget(choices: List<Pair<String, String>>, target: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = choices.firstOrNull { it.first == target }?.second ?: stringResource(R.string.editor_card_target_gone)
    Text(stringResource(R.string.editor_card_opens), fontSize = 13.sp, color = ChromeMuted)
    Box {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("card-target"), enabled = choices.any { it.first != target }) {
            Text(current, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("▾")
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 360.dp).penPressureFilter()) {
            choices.forEach { (id, title) ->
                DropdownMenuItem({ Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (id == target) FontWeight.SemiBold else null) }, { open = false; onPick(id) },
                    Modifier.testTag("card-target-$id"))
            }
        }
    }
}

/** A date card's date, time and format; [marker] is null for a new one. [onSave] gets the words and the moment, in milliseconds. */
@Composable
internal fun DateCardEditor(marker: InkText?, onSave: (marker: InkText?, words: String, moment: String) -> Unit) {
    val context = LocalContext.current
    val formats = listOf(
        "MMMM d, yyyy" to R.string.editor_date_long, "yyyy-MM-dd" to R.string.editor_date_short,
        "EEE, MMM d, yyyy" to R.string.editor_date_day, "MMM d, yyyy · h:mm a" to R.string.editor_date_time,
        "yyyy-MM-dd HH:mm" to R.string.editor_date_time_24, "h:mm a" to R.string.editor_time_12, "HH:mm" to R.string.editor_time_24,
    )
    // Read through the configuration so a locale change recomposes the formatted labels.
    val locale = LocalConfiguration.current.locales[0]
    var moment by remember(marker?.id) { mutableStateOf(marker?.target?.toLongOrNull() ?: System.currentTimeMillis()) }
    var pattern by remember(marker?.id) { mutableStateOf(formats.firstOrNull { (value, _) ->
        marker?.text == SimpleDateFormat(value, locale).format(Date(moment))
    }?.first ?: "MMMM d, yyyy") }
    // The system pickers take the device's theme; Folio's own may differ.
    val pickerTheme = if (FolioColors.dark) R.style.FolioPickerDark else R.style.FolioPickerLight
    Text(stringResource(R.string.editor_choose_date_time), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            val current = Calendar.getInstance().apply { timeInMillis = moment }
            android.app.DatePickerDialog(context, pickerTheme, { _, year, month, day ->
                moment = Calendar.getInstance().apply { timeInMillis = moment; set(year, month, day) }.timeInMillis
            }, current.get(Calendar.YEAR), current.get(Calendar.MONTH), current.get(Calendar.DAY_OF_MONTH)).show()
        }) { Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, locale).format(Date(moment))) }
        OutlinedButton(onClick = {
            val current = Calendar.getInstance().apply { timeInMillis = moment }
            android.app.TimePickerDialog(context, pickerTheme, { _, hour, minute ->
                moment = Calendar.getInstance().apply { timeInMillis = moment; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute) }.timeInMillis
            }, current.get(Calendar.HOUR_OF_DAY), current.get(Calendar.MINUTE), false).show()
        }) { Text(java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, locale).format(Date(moment))) }
    }
    Text(stringResource(R.string.editor_display_format), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    formats.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (value, label) -> FilterChip(selected = pattern == value, onClick = { pattern = value }, label = { Text(stringResource(label), fontSize = 11.sp) }) }
        }
    }
    val preview = SimpleDateFormat(pattern, locale).format(Date(moment))
    Text(stringResource(R.string.editor_preview, preview), fontSize = 14.sp)
    Button(onClick = {
        onSave(marker, preview, moment.toString())
    }, modifier = Modifier.fillMaxWidth()) { Text(if (marker == null) stringResource(R.string.editor_add_date_time) else stringResource(R.string.editor_update_date_time)) }
}
