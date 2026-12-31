package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.CalendarDays
import com.allient.folio.CalendarEvent
import com.allient.folio.DayHours
import com.allient.folio.DayPage
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcons
import com.allient.folio.HourMarks
import com.allient.folio.HourSquares
import com.allient.folio.LucideGlyph
import com.allient.folio.OutsideCalendar
import com.allient.folio.Stretch
import com.allient.folio.nowMillis
import knotes.shared.generated.resources.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.key
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import org.jetbrains.compose.resources.stringResource

private val HourHeight = 56.dp
/** Where the hours are named: wider with larger letters, so none is cut. */
private val Gutter: Dp @Composable get() = 60.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

/** The least room something takes among the hours, in minutes: a line of text. */
private const val LEAST = 30

/** The room for what is planned, which is written on, by that for what was done. */
private const val PLANNED = 1.8f

/** Something among the hours: planned, or [done] then (a note worked on, a book read). */
private class HourItem(val title: String, val time: String, val done: Boolean, val tag: String, val book: Boolean = false, val outside: Boolean = false, val calendar: OutsideCalendar? = null, val event: CalendarEvent? = null, val onOpen: () -> Unit)

/** The hours, and beside those of one day its page to write on, or under them the way to it. Upright there is room under the page for the day's [panel]. */
@Composable
internal fun DayByHours(host: CalendarHost, day: Int, one: Boolean, pad: Dp, bottomSpace: Dp, inPlace: Boolean, panel: @Composable (Modifier) -> Unit, hours: @Composable (Modifier) -> Unit) {
    val memo = host.memo?.takeIf { inPlace && one }
    if (memo != null) Row(Modifier.fillMaxSize().padding(start = pad, end = pad, bottom = bottomSpace - 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        hours(Modifier.weight(1f).fillMaxHeight())
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // The whole page under its bar, and what is left of the height.
            val page = maxWidth * 1.6f + 53.dp; val rest = maxHeight - page - 12.dp
            if (rest < 140.dp) memo(day, Modifier.fillMaxSize())
            else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { memo(day, Modifier.fillMaxWidth().height(page)); panel(Modifier.fillMaxWidth().weight(1f)) }
        }
    }
    else Column(Modifier.fillMaxSize().padding(start = if (pad > 16.dp) pad else 8.dp, end = if (pad > 16.dp) pad else 8.dp, bottom = bottomSpace - 16.dp)) {
        hours(Modifier.weight(1f).fillMaxWidth())
        if (one) WriteRow(host, day)
    }
}

/**
 * [days] by hours. One day has what was planned beside what was done, so they can be compared; a week has both in the
 * column of each day. With [pen] the pen writes on the hours of what is planned. A tap on a free hour makes an event there,
 * with what is written there as its name, and an event of Folio is held and dragged to another time or day.
 */
@Composable
internal fun HoursView(host: CalendarHost, days: List<Int>, linesOf: @Composable (Int) -> List<DayLine>, pen: Boolean, modifier: Modifier, onEvent: (CalendarEvent) -> Unit, onAdd: (day: Int, minute: Int) -> Unit, onMove: (CalendarEvent, day: Int, minute: Int, ink: Set<String>?) -> Unit, onDay: (Int) -> Unit) =
    BoxWithConstraints(modifier.clip(RoundedCornerShape(20.dp)).background(FolioColors.Surface).border(1.dp, FolioColors.Hairline, RoundedCornerShape(20.dp)).testTag("calendar-hours")) {
        val one = days.singleOrNull()
        // On a phone the days of a week are too narrow for words: they show when, and a tap opens the day, which says what.
        val words = (maxWidth - Gutter) / days.size >= 64.dp
        val lines = days.associateWith { linesOf(it) }
        fun timed(line: DayLine) = line.minute >= 0 || (line.outside?.until ?: -1) >= 0
        val planned = days.associateWith { day -> lines.getValue(day).filter(::timed).map { line ->
            val from = line.minute.coerceAtLeast(0); val until = line.event?.until ?: line.outside?.until ?: -1
            val time = line.outside?.let { outsideTime(it, host.words) } ?: (host.words.time(from) + if (until >= 0) " – " + host.words.time(until % DayHours.MINUTES) else "")
            // One that has no end today goes on tomorrow when it is of another calendar; Folio's own just does not say.
            val to = if (until >= 0) until else if (line.outside != null && line.outside.event.end > line.outside.event.start) DayHours.MINUTES else from
            Triple(HourItem(line.title, time, false, "calendar-block-${line.event?.id ?: line.title}", outside = line.outside != null, calendar = line.calendar, event = line.event) { line.event?.let(onEvent) ?: line.onOpen?.invoke() }, from, to)
        } }
        val done = remember(host.notes, host.books, days, host.words) { days.associateWith { day ->
            fun items(times: List<Stretch>, title: String, tag: String, book: Boolean, onOpen: () -> Unit) = times.mapNotNull { DayHours.on(day, it, host.minuteOf) }.map {
                Triple(HourItem(title, host.words.time(it.first % DayHours.MINUTES) + if (it.last > it.first) " – " + host.words.time(it.last % DayHours.MINUTES) else "", true, tag, book, onOpen = onOpen), it.first, it.last)
            }
            host.notes[day].orEmpty().flatMap { note -> items(note.times, note.title, "calendar-done-${note.noteId}", false) { host.onOpenPage(DayPage(note.noteId, note.pageId, note.title, own = false, written = true)) } } +
                host.books[day].orEmpty().flatMap { book -> items(book.times, book.title, "calendar-done-${book.bookId}", true) { host.onOpenBook(book.bookId) } }
        } }
        var instant by remember { mutableStateOf(nowMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(30_000); instant = nowMillis() } }
        val now = (host.minuteOf(instant) - host.today * CalendarEvent.DAY_MINUTES).toInt().takeIf { it in 0 until DayHours.MINUTES }
        Column(Modifier.fillMaxSize()) {
            // The names of the columns.
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(Gutter), contentAlignment = Alignment.Center) {
                    if (one != null) HomeIconButton(Symbol.Plus, stringResource(Res.string.calendar_new_event), false, { onAdd(one, now?.takeIf { one == host.today }?.let { (it / 60 + 1).coerceAtMost(23) * 60 } ?: (9 * 60)) }, tag = "calendar-hours-add")
                }
                if (one != null) {
                    LaneName(stringResource(Res.string.calendar_planned), Modifier.weight(PLANNED)); LaneName(stringResource(Res.string.calendar_done), Modifier.weight(1f))
                } else days.forEach { day ->
                    val name = host.words.fullDay(day)
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onDay(day) }.testTag("calendar-week-$day").clearAndSetSemantics { contentDescription = name; role = Role.Button; onClick { onDay(day); true } }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(host.words.weekday(CalendarDays.weekday(day)), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = FolioColors.Muted, maxLines = 1)
                        DayNumber(day, day == host.today, false)
                    }
                }
            }
            // What has no hour stands over them.
            val whole = lines.mapValues { (_, all) -> all.filterNot(::timed) }
            if (whole.values.any { it.isNotEmpty() }) Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
                Spacer(Modifier.width(Gutter))
                if (one != null) Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    whole.getValue(one).forEach { line -> WholeDay(line, Modifier.widthIn(max = 220.dp).heightIn(min = 36.dp)) { line.event?.let(onEvent) ?: line.onOpen?.invoke() } }
                } else days.forEach { day ->
                    val all = whole.getValue(day); val shown = all.take(if (all.size > 2) 1 else 2)
                    Column(Modifier.weight(1f).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (!words) { if (all.isNotEmpty()) Box(Modifier.fillMaxWidth().height(10.dp).background(LocalHomeStyle.current.soft, RoundedCornerShape(4.dp))) }
                        else {
                            shown.forEach { line -> WholeDay(line, Modifier.fillMaxWidth()) { line.event?.let(onEvent) ?: line.onOpen?.invoke() ?: onDay(day) } }
                            if (all.size > shown.size) Text("+${all.size - shown.size}", Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) { onDay(day) }.padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = FolioColors.Muted)
                        }
                    }
                }
            }
            HorizontalDivider(color = FolioColors.Hairline)
            val tall = with(LocalDensity.current) { HourHeight.toPx() }
            val scroll = rememberScrollState(remember {
                (DayHours.opening((planned.values + done.values).flatten().minOfOrNull { it.second }, now?.takeIf { host.today in days }) * tall - tall / 5).toInt().coerceAtLeast(0)
            })
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                val line = FolioColors.Hairline; val gutter = Gutter
                Row(Modifier.fillMaxWidth().height(HourHeight * 24).drawBehind {
                    for (hour in 1..23) drawLine(line, Offset(gutter.toPx(), hour * tall), Offset(size.width, hour * tall), 1.dp.toPx())
                    val room = size.width - gutter.toPx()
                    for (at in if (one != null) listOf(0f, PLANNED / (PLANNED + 1)) else days.indices.map { it / days.size.toFloat() }) { val x = gutter.toPx() + room * at; drawLine(line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()) }
                }) {
                    Box(Modifier.width(Gutter).fillMaxHeight().clearAndSetSemantics {}) {
                        // The name of an hour stands at its line, and leaves its place to the time it is now.
                        for (hour in 1..23) if (now == null || host.today !in days || kotlin.math.abs(now - hour * 60) > 14) Text(host.words.time(hour * 60), Modifier.fillMaxWidth().offset(y = HourHeight * hour - 9.dp).padding(end = 6.dp), fontSize = 11.sp, lineHeight = 18.sp, color = FolioColors.Muted, textAlign = TextAlign.End, maxLines = 1)
                    }
                    fun items(day: Int) = if (one != null) planned.getValue(day) else planned.getValue(day) + done.getValue(day)
                    val names: @Composable (HourMarks?) -> Unit = { marks -> Row(Modifier.fillMaxSize()) { days.forEach { day ->
                        if (one != null) Lane(items(day), true, true, day, days, host.words, Modifier.weight(1f), onAdd, onMove, marks = marks)
                        else Lane(items(day), words, false, day, days, host.words, Modifier.weight(1f).testTag("calendar-column-$day"), if (words) onAdd else { on, _ -> onDay(on) }, onMove.takeIf { words }, if (words) null else { { onDay(day) } }, marks)
                    } } }
                    val hourPen = host.hourPen?.takeIf { pen && words }
                    val share = if (one != null) PLANNED else days.size.toFloat()
                    if (hourPen == null) Box(Modifier.weight(share).fillMaxHeight()) { names(null) }
                    else BoxWithConstraints(Modifier.weight(share).fillMaxHeight()) {
                        hourPen(HourSquares(days.first(), days.size, maxWidth / days.size / HourHeight, FolioColors.dark), HourHeight, one ?: days.first(), Modifier.fillMaxSize(), { x, minute ->
                            // A dot of the pen is a tap on what is there.
                            val column = (x * days.size).toInt().coerceIn(days.indices); val part = x * days.size - column
                            val block = DayHours.lay(items(days[column]), LEAST).firstOrNull { minute in it.from until it.to && (part * it.columns).toInt() == it.column }
                            if (block != null) block.item.onOpen() else onAdd(days[column], minute)
                        }) { ink, marks ->
                            Row(Modifier.fillMaxSize()) { days.forEach { day -> Grounds(items(day), Modifier.weight(1f)) } }
                            ink(); names(marks)
                        }
                    }
                    if (one != null) Lane(done.getValue(one), true, true, one, days, host.words, Modifier.weight(1f), null, null)
                }
                // You are here.
                if (now != null && host.today in days) Row(Modifier.fillMaxWidth().offset(y = HourHeight * (now / 60f) - 10.dp).height(20.dp).clearAndSetSemantics {}.testTag("calendar-now"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(Gutter).padding(horizontal = 3.dp).fillMaxHeight().background(FolioColors.Marker, CircleShape), contentAlignment = Alignment.Center) { Text(host.words.time(now), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = FolioColors.OnMarker, maxLines = 1) }
                    val column = days.indexOf(host.today)
                    if (column > 0) Spacer(Modifier.weight(column.toFloat()))
                    Box(Modifier.weight(1f).height(3.dp).background(FolioColors.Marker, CircleShape))
                    if (column < days.lastIndex) Spacer(Modifier.weight((days.lastIndex - column).toFloat()))
                }
            }
        }
    }

@Composable
private fun LaneName(name: String, modifier: Modifier) = Text(name, modifier.padding(start = 8.dp), fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** The hours of one column, with what is there. */
@Composable
private fun Lane(items: List<Triple<HourItem, Int, Int>>, words: Boolean, detail: Boolean, day: Int, days: List<Int>, names: CalendarWords, modifier: Modifier, onFree: ((day: Int, minute: Int) -> Unit)?, onMove: ((CalendarEvent, day: Int, minute: Int, ink: Set<String>?) -> Unit)?, onAny: (() -> Unit)? = null, marks: HourMarks? = null) {
    val bare = marks != null
    val free by rememberUpdatedState(onFree)
    // What is held, and how far it was dragged. Its column lies over the others meanwhile.
    var held by remember { mutableStateOf<CalendarEvent?>(null) }
    var by by remember { mutableStateOf(Offset.Zero) }
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(modifier.zIndex(if (held != null) 1f else 0f).fillMaxHeight().pointerInput(day) { detectTapGestures { at -> free?.invoke(day, (at.y / HourHeight.toPx() * 60).toInt().coerceIn(0, DayHours.MINUTES - 1)) } }) {
        val width = maxWidth - 3.dp
        // What is written belongs to what is planned: work done meanwhile, beside it in a week, takes no part of that.
        val plans = if (marks == null) emptyMap() else DayHours.lay(items.filter { !it.first.done }, LEAST).associateBy { it.item }
        DayHours.lay(items, LEAST).forEach { block ->
            val item = block.item; val each = width / block.columns; val height = HourHeight * ((block.to - block.from) / 60f)
            val event = item.event
            // Where it is written by hand, that is its name; the same in type would only lie over it.
            val plan = plans[item] ?: block; val left = plan.column / plan.columns.toFloat(); val right = (plan.column + 1) / plan.columns.toFloat()
            val named = marks?.written(day, block.from, minOf(block.to, block.from + if (detail) 42 else 24), left, right) == true && !item.done
            if (event == null || onMove == null) Block(item, words && !named, detail, height, Modifier.offset(x = 2.dp + each * block.column, y = HourHeight * (block.from / 60f)).size(each, height).padding(1.dp), bare, onAny ?: item.onOpen)
            else key(event.id) {
                val lifted = held?.id == event.id; val density = LocalDensity.current
                // To the quarter of an hour, on this day or, for what does not come back, on another one of the week.
                fun minute() = DayHours.moved(event.minute, event.length, with(density) { by.y.toDp() } / HourHeight * 60)
                fun column() = if (event.repeat.isEmpty()) (days.indexOf(day) + (with(density) { by.x.toDp() } / maxWidth).roundToInt()).coerceIn(days.indices) else days.indexOf(day)
                val drop by rememberUpdatedState { if (minute() != event.minute || days[column()] != day) onMove(event, days[column()], minute(), marks?.on(day, block.from, block.to, left, right)) }
                val now = if (lifted) HourItem(item.title, names.time(minute()), false, item.tag, event = event, onOpen = item.onOpen) else item
                Block(now, words && (!named || lifted), detail || lifted, if (lifted) maxOf(height, 44.dp) else height,
                    (if (lifted) Modifier.zIndex(1f).offset(x = 2.dp + maxWidth * (column() - days.indexOf(day)), y = HourHeight * (minute() / 60f)).size(width, maxOf(height, 44.dp)).shadow(6.dp, RoundedCornerShape(8.dp))
                    else Modifier.offset(x = 2.dp + each * block.column, y = HourHeight * (block.from / 60f)).size(each, height).padding(1.dp)).pointerInput(event.id) {
                        detectDragGesturesAfterLongPress(onDragStart = { held = event; by = Offset.Zero; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                            onDragEnd = { drop(); held = null }, onDragCancel = { held = null }) { change, amount -> change.consume(); by += amount }
                    }, bare && !lifted, item.onOpen)
            }
        }
    }
}

/** The grounds alone of what stands in a column: the pen's ink lies over them and under the names. */
@Composable
private fun Grounds(items: List<Triple<HourItem, Int, Int>>, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxHeight()) {
    val width = maxWidth - 3.dp
    DayHours.lay(items, LEAST).forEach { block -> val each = width / block.columns
        Box(Modifier.offset(x = 2.dp + each * block.column, y = HourHeight * (block.from / 60f)).size(each, HourHeight * ((block.to - block.from) / 60f)).padding(1.dp).ground(block.item))
    }
}

@Composable
private fun Modifier.ground(item: HourItem): Modifier {
    val style = LocalHomeStyle.current; val shape = RoundedCornerShape(8.dp)
    return clip(shape).background(if (item.done || item.outside) FolioColors.Surface else style.soft).border(1.dp, if (item.done || item.outside) FolioColors.Hairline else style.soft, shape)
}

/** What is planned lies on a soft ground; what was done has a stroke of the accent at its side, as written there. In a week, without [detail], the name has all the room: its place says the time. */
@Composable
private fun Block(item: HourItem, words: Boolean, detail: Boolean, height: Dp, modifier: Modifier, bare: Boolean, onOpen: () -> Unit) {
    val style = LocalHomeStyle.current; val label = item.title + ", " + item.time
    Row(modifier.then(if (bare) Modifier.clip(RoundedCornerShape(8.dp)) else Modifier.ground(item))
        .clickable(role = Role.Button, onClick = onOpen).testTag(item.tag).clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { onOpen(); true } }) {
        if (item.done) Box(Modifier.width(4.dp).fillMaxHeight().background(style.accent))
        if (words) Column(Modifier.weight(1f).padding(start = 5.dp, end = 3.dp, top = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.outside) Box(Modifier.padding(end = 4.dp)) { CalendarDot(item.calendar, 6) }
                if (item.done && detail) LucideGlyph(if (item.book) FolioIcons.Book else FolioIcons.Pencil, Modifier.padding(end = 4.dp).size(12.dp), style.accent)
                Text(item.title, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = if (item.done || item.outside) FolioColors.Ink else style.title, maxLines = if (detail) (if (height >= 72.dp) 2 else 1) else ((height - 8.dp) / 16.dp).toInt().coerceIn(1, 4), overflow = TextOverflow.Ellipsis)
            }
            if (detail && height >= 44.dp) Text(item.time, fontSize = 11.sp, lineHeight = 15.sp, color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WholeDay(line: DayLine, modifier: Modifier, onOpen: () -> Unit) {
    val style = LocalHomeStyle.current
    Row(modifier.clip(RoundedCornerShape(8.dp)).background(if (line.outside != null) FolioColors.Surface else style.soft).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 6.dp, vertical = 3.dp).testTag("calendar-whole-${line.event?.id ?: line.title}"), verticalAlignment = Alignment.CenterVertically) {
        if (line.outside != null) Box(Modifier.padding(end = 4.dp)) { CalendarDot(line.calendar, 6) }
        Text(line.title, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = if (line.outside != null) FolioColors.Ink else style.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
