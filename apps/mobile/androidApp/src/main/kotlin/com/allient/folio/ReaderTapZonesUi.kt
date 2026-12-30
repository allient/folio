package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.reader.TapAction
import com.allient.folio.reader.TapZones

/** Gestures: what a tap does in each part of the page, as small pages to choose from. */
@Composable
internal fun TapZonesRow(zones: TapZones, onChange: (TapZones) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val own = !zones.standard && zones !in TapZones.Presets
    Text(stringResource(R.string.reader_tap_zones), Modifier.padding(top = 16.dp, bottom = 8.dp), fontSize = 14.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ZonesTile(TapZones(), stringResource(R.string.reader_tap_standard), zones.standard, "tap-zones-sides") { onChange(TapZones()) }
        ZonesTile(TapZones.Forward, stringResource(R.string.reader_tap_forward), zones == TapZones.Forward, "tap-zones-forward") { onChange(TapZones.Forward) }
        ZonesTile(TapZones.Corner, stringResource(R.string.reader_tap_corner), zones == TapZones.Corner, "tap-zones-corner") { onChange(TapZones.Corner) }
        ZonesTile(if (own) zones else TapZones.Thirds, stringResource(R.string.reader_parts_custom), own, "tap-zones-own") { editing = true }
    }
    HorizontalDivider()
    if (editing) TapZonesDialog(if (own) zones else TapZones.Thirds, { editing = false; onChange(it) }) { editing = false }
}

@Composable
private fun ZonesTile(zones: TapZones, label: String, on: Boolean, tag: String, onClick: () -> Unit) {
    val line = if (on) FolioColors.SageStrong else ChromeLine
    Column(Modifier.width(92.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton, onClick = onClick).testTag(tag).semantics(mergeDescendants = true) { selected = on }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val ink = ChromeInk
        Canvas(Modifier.size(66.dp, 88.dp).border(if (on) 2.dp else 1.dp, line, RoundedCornerShape(8.dp))) {
            fun place(action: TapAction, x: Float, y: Float) = sign(action, Offset(size.width * x, size.height * y), 5.dp.toPx(), ink)
            if (zones.standard) { place(TapAction.Previous, .14f, .5f); place(TapAction.Menu, .5f, .5f); place(TapAction.Next, .86f, .5f) }
            else zones.squares.forEachIndexed { index, action -> place(action, (index % 3 + .5f) / 3, (index / 3 + .5f) / 3) }
        }
        Text(label, Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = ChromeInk, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** An arrow back or on, the lines of a menu, or a dot where a tap does nothing. */
private fun DrawScope.sign(action: TapAction, at: Offset, r: Float, ink: Color) {
    val width = 1.5.dp.toPx()
    fun line(x: Float, y: Float, toX: Float, toY: Float) = drawLine(ink, at + Offset(x * r, y * r), at + Offset(toX * r, toY * r), width, StrokeCap.Round)
    when (action) {
        TapAction.Previous -> { line(.5f, -1f, -.5f, 0f); line(-.5f, 0f, .5f, 1f) }
        TapAction.Next -> { line(-.5f, -1f, .5f, 0f); line(.5f, 0f, -.5f, 1f) }
        TapAction.Menu -> for (y in -1..1) line(-1f, y * .8f, 1f, y * .8f)
        TapAction.Nothing -> drawCircle(ink.copy(alpha = .35f), width, at)
    }
}

/** The person's own zones: the page in nine squares, each of which goes on to its next action with a tap. */
@Composable
private fun TapZonesDialog(zones: TapZones, onDone: (TapZones) -> Unit, onDismiss: () -> Unit) {
    var stored by rememberSaveable { mutableStateOf(zones.stored()) }
    val shown = TapZones.of(stored)
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 420.dp).fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("tap-zones-dialog")) {
            Column(Modifier.padding(vertical = 16.dp)) {
                Text(stringResource(R.string.reader_tap_zones), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    Text(stringResource(R.string.reader_tap_hint), Modifier.padding(top = 4.dp, bottom = 12.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val shape = RoundedCornerShape(12.dp)
                    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, ChromeLine, shape)) {
                        for (row in 0..2) Row(Modifier.fillMaxWidth().height(112.dp)) {
                            for (column in 0..2) {
                                val index = row * 3 + column; val action = shown.squares[index]
                                val label = stringResource(when (action) {
                                    TapAction.Previous -> R.string.reader_previous_page
                                    TapAction.Next -> R.string.reader_next_page
                                    TapAction.Menu -> R.string.reader_tap_menu
                                    TapAction.Nothing -> R.string.reader_tap_nothing
                                })
                                val ink = if (action == TapAction.Nothing) ChromeMuted else ChromeInk
                                Column(Modifier.weight(1f).fillMaxHeight().border(.5.dp, ChromeLine).clickable(role = Role.Button) { stored = shown.changed(index).stored() }
                                    .testTag("tap-square-$index").semantics(mergeDescendants = true) { contentDescription = label }.padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Canvas(Modifier.size(24.dp)) { sign(action, Offset(size.width / 2, size.height / 2), 8.dp.toPx(), ink) }
                                    Text(label, Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 15.sp, color = ink, textAlign = TextAlign.Center, maxLines = 2)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onDismiss) { Text(stringResource(R.string.reader_cancel)) }
                    TextButton({ onDone(shown) }, Modifier.testTag("tap-zones-done")) { Text(stringResource(R.string.reader_parts_use)) }
                }
            }
        }
    }
}
