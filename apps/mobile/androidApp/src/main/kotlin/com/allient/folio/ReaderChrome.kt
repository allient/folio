package com.allient.folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat

@Composable
/** [tag] is the stable English name behind the test tag; [label] is the translated text. */
internal fun ReaderGestureToggle(label: String, checked: Boolean, enabled: Boolean = true, tag: String = label, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.testTag("reader-gesture-${stableControlSlug(tag)}").semantics { contentDescription = label })
    }
    HorizontalDivider()
}


@Composable
internal fun ReaderStatusLine(position: String, chapter: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var battery by remember { mutableIntStateOf(-1) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                now = System.currentTimeMillis()
                if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    battery = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)?.let { receiver.onReceive(context, it) }
        onDispose { context.unregisterReceiver(receiver) }
    }
    val ink = MaterialTheme.colorScheme.onSurface
    Row(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 7.dp).testTag("reader-status-line"), verticalAlignment = Alignment.CenterVertically) {
        Text(android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(now)), fontSize = 11.sp)
        if (battery >= 0) {
            Canvas(Modifier.padding(start = 10.dp, end = 4.dp).size(20.dp, 10.dp)) {
                drawRect(ink, size = Size(size.width * .88f, size.height), style = Stroke(1.dp.toPx()))
                drawRect(ink, topLeft = Offset(size.width * .9f, size.height * .3f), size = Size(size.width * .1f, size.height * .4f))
                drawRect(ink, topLeft = Offset(2.dp.toPx(), 2.dp.toPx()), size = Size((size.width * .88f - 4.dp.toPx()) * battery / 100f, size.height - 4.dp.toPx()))
            }
            val level = readerPercent(battery / 100.0)
            val description = stringResource(R.string.reader_battery, level)
            Text(level, Modifier.semantics { contentDescription = description }, fontSize = 11.sp)
        }
        Text(chapter, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(position, fontSize = 11.sp)
    }
}

/** A brightness slider for the PDF: darker to the left, lighter to the right, the middle is the page as it is. */
@Composable
internal fun ReaderBrightnessRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(112.dp), fontSize = 14.sp)
        ThinSlider(value, -PDF_BRIGHTNESS_RANGE..PDF_BRIGHTNESS_RANGE, onChange, Modifier.weight(1f).testTag("reader-brightness").semantics { contentDescription = label })
    }
}

/** How far the PDF brightness slider goes each way, in the colour offset the page is drawn with (0 to 255). */
internal const val PDF_BRIGHTNESS_RANGE = 80f

/** Compact endpoint symbols and a numeric slider, stacked on phone widths. */
@Composable
internal fun ReaderContrastRow(label: String, value: Int, maximum: Int, kind: String, tag: String = label, onChange: (Int) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val endpoint: @Composable (Boolean) -> Unit = { strong ->
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            if (kind == "bold") Text("B", fontSize = 26.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Light)
            else Canvas(Modifier.size(24.dp)) {
                if (kind == "sharpen") {
                    val triangle = Path().apply { moveTo(size.width / 2, 1f); lineTo(size.width - 1, size.height - 2); lineTo(1f, size.height - 2); close() }
                    drawPath(triangle, ink, style = Stroke(1.dp.toPx()))
                    if (strong) drawPath(Path().apply { moveTo(size.width / 2, 1f); lineTo(size.width - 1, size.height - 2); lineTo(size.width / 2, size.height - 2); close() }, ink)
                    else repeat(3) { n -> val y = size.height * (.45f + n * .16f); drawLine(ink, Offset(size.width * .4f, y), Offset(size.width * .65f, y), 1.dp.toPx()) }
                } else {
                    drawCircle(ink, radius = size.minDimension * .43f, style = Stroke(1.dp.toPx()))
                    if (kind == "dark" && strong) drawArc(ink, -90f, 180f, true, topLeft = Offset(size.width * .07f, size.height * .07f), size = Size(size.width * .86f, size.height * .86f))
                    if (kind == "bleach" && !strong) repeat(3) { n -> drawLine(ink, Offset(size.width * .25f, size.height * (.3f + n * .2f)), Offset(size.width * .75f, size.height * (.3f + n * .2f)), 1.dp.toPx()) }
                }
            }
        }
    }
    val controls: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            endpoint(false)
            ThinSlider(value.toFloat(), 0f..maximum.toFloat(), { onChange(it.toInt()) }, steps = maximum - 1,
                modifier = Modifier.weight(1f).testTag("reader-contrast-${stableControlSlug(tag)}").semantics { contentDescription = label })
            endpoint(true)
            Text("$value", Modifier.width(32.dp), fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        if (maxWidth < 440.dp) Column {
            Text(label, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            controls()
        } else Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(.3f), fontSize = 14.sp)
            Box(Modifier.weight(.7f)) { controls() }
        }
    }
}

/** Deliberately quiet, high-contrast chrome, matching the paper-first reader. Compact: 50 dp tall with a 22 dp icon over a short label. */
@Composable private fun ReaderActionLayout(
    label: String, tag: String, modifier: Modifier, active: Boolean, enabled: Boolean, onClick: () -> Unit,
    icon: @Composable (tint: Color) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    // What is chosen stands on the same soft ground as in the notebook's bar.
    Column(modifier.testTag("reader-${stableControlSlug(tag)}").heightIn(min = 50.dp).clickable(enabled, role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = label; selected = active },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.padding(bottom = 1.dp).size(width = 44.dp, height = 28.dp).clip(RoundedCornerShape(14.dp))
            .background(if (active) FolioColors.Well else Color.Transparent), contentAlignment = Alignment.Center) {
            icon(if (!enabled) ink.copy(alpha = .3f) else ink)
        }
        // A long name gets a little smaller before it is cut.
        Text(label, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(8.5.sp, 10.5.sp, .25.sp), lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (!enabled) ink.copy(alpha = .3f) else ink)
    }
}

@Composable internal fun ReaderAction(
    icon: InkIcon, label: String, modifier: Modifier = Modifier,
    active: Boolean = false, enabled: Boolean = true, tag: String = label, onClick: () -> Unit,
) = ReaderActionLayout(label, tag, modifier, active, enabled, onClick) { tint -> InkSymbol(icon, Modifier.size(22.dp), tint) }

/** Same bar button with a Lucide icon, for reader controls that have no custom Folio glyph. */
@Composable internal fun ReaderAction(
    icon: ImageVector, label: String, modifier: Modifier = Modifier,
    active: Boolean = false, enabled: Boolean = true, tag: String = label, onClick: () -> Unit,
) = ReaderActionLayout(label, tag, modifier, active, enabled, onClick) { tint -> LucideGlyph(icon, Modifier.size(22.dp), tint) }

@Composable internal fun ReaderSettingRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.widthIn(min = 100.dp).weight(.35f), fontSize = 14.sp)
        InkToolButton(InkIcon.Minus, stringResource(R.string.reader_decrease, label), { onChange((value - 1f).coerceAtLeast(range.start)) }, buttonSize = 48.dp, tint = MaterialTheme.colorScheme.onSurface)
        ThinSlider(value.coerceIn(range.start, range.endInclusive), range, onChange, Modifier.weight(.65f))
        InkToolButton(InkIcon.PlusSmall, stringResource(R.string.reader_increase, label), { onChange((value + 1f).coerceAtMost(range.endInclusive)) }, buttonSize = 48.dp, tint = MaterialTheme.colorScheme.onSurface)
        Text("${value.toInt()}", Modifier.width(30.dp), fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}


/** One reader pen button: the bar [label] ("Pen", "Highlight", …) and the shared notebook preset it draws with. */
internal data class ReaderBrushSlot(val label: String, val brush: BrushStyle)

/** The bar label of a pen: its preset label, with the highlighter shortened so the bar stays compact. */
private fun readerPenLabel(brush: BrushStyle) = if (brush.label == "Highlighter") "Highlight" else brush.label

/**
 * The pens the reader offers: every pen saved in the shared notebook [presets], in the user's order, so colours,
 * widths and several highlighters carry over and one tap picks any of them. The [selected] brush is appended when it
 * is not among them, so the pen in use is always visible. Without any saved pen the catalog's Pen, Highlighter and
 * Pencil stand in.
 */
internal fun readerBrushes(presets: List<BrushStyle>, selected: BrushStyle): List<ReaderBrushSlot> {
    val saved = presets.filterNot { it.eraser }.ifEmpty { listOf("Pen", "Highlighter", "Pencil").map { type -> brushes.first { it.name == type } } }
    val extra = selected.takeIf { pen -> !pen.eraser && saved.none { it.presetId == pen.presetId } }
    return (saved + listOfNotNull(extra)).map { ReaderBrushSlot(readerPenLabel(it), it) }
}

/**
 * The reader pens in the top bar. Tap picks a pen and starts drawing; tapping the pen in use again (or long-pressing
 * any pen) opens its settings (width, colour, type, add or delete a preset) from the shared [brushes]. Back returns to reading.
 */
@Composable internal fun ReaderBrushButtons(
    slots: List<ReaderBrushSlot>, brushes: BrushPresetsState, drawing: Boolean,
    visible: Int, onBrush: (BrushStyle) -> Unit, onBrushChange: (BrushStyle) -> Unit, settings: Boolean, onSettings: (Boolean) -> Unit,
) {
    // The pens scroll in their own strip, so every saved pen is one tap away while the eraser, undo and the other
    // actions stay in place. Half a pen at the edge says there are more.
    val slotPx = with(androidx.compose.ui.platform.LocalDensity.current) { PenSlot.toPx() }
    fun target() = slots.indexOfFirst { it.brush.presetId == brushes.selected.presetId }.let { if (it >= 0) (it * slotPx - slotPx).toInt().coerceAtLeast(0) else 0 }
    // The bar leaves the composition when the controls hide: the strip must start where the chosen pen is, never at 0 and then
    // slide there (it looked like the pens shook each time the toolbar opened).
    val scroll = rememberScrollState(target())
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(brushes.selected.presetId, slots.size) {
        if (!placed) { placed = true; return@LaunchedEffect }
        if (target() >= 0 && slots.any { it.brush.presetId == brushes.selected.presetId }) scroll.animateScrollTo(target())
    }
    Row(Modifier.width(penStrip(slots.size, visible)).horizontalFadeEdges(scroll, scroll.canScrollBackward || scroll.canScrollForward, fade = 18.dp).horizontalScroll(scroll)) {
        slots.forEach { slot ->
            val active = drawing && slot.brush.presetId == brushes.selected.presetId
            val description = stringResource(R.string.reader_brush_description, slot.label, slot.brush.label)
            Box {
                StandingPen(slot.brush.name, Color(slot.brush.color), active, modifier = Modifier.testTag("reader-brush-${stableControlSlug(slot.label)}")
                    .combinedClickable(interactionSource = null, indication = null, role = Role.Button, onClick = { if (active) onSettings(true) else onBrush(slot.brush) },
                        onLongClick = { onBrush(slot.brush); onSettings(true) })
                    .semantics { contentDescription = description; selected = active }, first = slot === slots.first(), last = slot === slots.last())
                DropdownMenu(settings && slot.brush.presetId == brushes.selected.presetId, onDismissRequest = { onSettings(false) },
                    modifier = Modifier.semantics { testTagsAsResourceId = true }.penPressureFilter().width(400.dp).heightIn(max = 900.dp)) {
                    BrushSettings(brushes.selected, brushes.options, onBrushChange,
                        onAdd = { val added = brushes.add(brushes.selected); onBrush(added); onSettings(true) },
                        onDelete = { if (brushes.delete()) { onBrush(brushes.selected); onSettings(false) } })
                }
            }
        }
        EditPensButton(brushes)
    }
}

/** The reading-mode switch before the pens: marked while no pen or eraser is active; tapping it while writing returns to reading. */
@Composable internal fun ReaderReadAction(active: Boolean, onClick: () -> Unit) =
    InkRailButton(InkIcon.ReaderRead, stringResource(R.string.reader_read), onClick, active, tag = "reader-read")

/** A thin vertical line that sets the pens section apart from the other buttons of the bar. */
@Composable internal fun ReaderBarDivider() = ChromeDivider()

/** One width for every button of the Display card, so its rows stand in columns: five of them fill the card. */
/** Four fit side by side on a phone. */
internal val ReaderFormatCell @Composable get() = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 480) 84.dp else 99.dp

@Composable internal fun ReaderFormatRow(label: String, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text(label, Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ChromeMuted)
        // What does not fit goes below: a row to scroll hid its last choices on a phone.
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth()) { content() }
    }
}

/** A share (0.0–1.0) as a percentage in the app language ("45%", "45 %"). */
/**
 * How far through an EPUB, 0..1, from Readium's locator: the whole book's progression, else the chapter's. Readium gives NaN
 * for some books (a resource of length 0), and NaN crashed the progress bar ("current must not be NaN") and cannot be saved.
 */
internal fun epubFraction(total: Double?, chapter: Double?): Double =
    listOfNotNull(total, chapter).firstOrNull { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0

internal fun readerPercent(fraction: Double): String = java.text.NumberFormat.getPercentInstance().format(fraction)

/** The translated name of a bottom tab; the English [name] stays the state key and test tag. */
@Composable internal fun readerTabLabel(name: String): String = when (name) {
    "Contents" -> stringResource(R.string.reader_contents)
    "Format" -> stringResource(R.string.reader_tab_format)
    "Contrast" -> stringResource(R.string.reader_tab_contrast)
    "Split View" -> stringResource(R.string.reader_tab_split_view)
    else -> name
}

/** Keeps an [InkToolButton]'s English `action-…` test tag when its label is translated (the outer tag wins). */
internal fun Modifier.actionTag(english: String): Modifier = testTag("action-${stableControlSlug(english)}")
