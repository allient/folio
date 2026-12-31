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
import com.allient.folio.LucideGlyph
import com.allient.folio.OutsideCalendar
import com.allient.folio.Stretch
import com.allient.folio.nowMillis
import knotes.shared.generated.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

private val HourHeight = 56.dp
private val Gutter = 60.dp

/** The least room something takes among the hours, in minutes: a line of text. */
private const val LEAST = 30

/** Something among the hours: planned, or [done] then (a note worked on, a book read). */
private class HourItem(val title: String, val time: String, val done: Boolean, val tag: String, val book: Boolean = false, val outside: Boolean = false, val calendar: OutsideCalendar? = null, val onOpen: () -> Unit)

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
 * column of each day. A tap on a free hour makes an event there.
 */
@Composable
internal fun HoursView(host: CalendarHost, days: List<Int>, linesOf: @Composable (Int) -> List<DayLine>, modifier: Modifier, onEvent: (CalendarEvent) -> Unit, onAdd: (day: Int, minute: Int) -> Unit, onDay: (Int) -> Unit) =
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
            Triple(HourItem(line.title, time, false, "calendar-block-${line.event?.id ?: line.title}", outside = line.outside != null, calendar = line.calendar) { line.event?.let(onEvent) ?: line.onOpen?.invoke() }, from, to)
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
                    LaneName(stringResource(Res.string.calendar_planned), Modifier.weight(1f)); LaneName(stringResource(Res.string.calendar_done), Modifier.weight(1f))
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
                    val columns = if (one != null) 2 else days.size
                    for (at in 0 until columns) { val x = gutter.toPx() + (size.width - gutter.toPx()) * at / columns; drawLine(line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()) }
                }) {
                    Box(Modifier.width(Gutter).fillMaxHeight().clearAndSetSemantics {}) {
                        // The name of an hour stands at its line, and leaves its place to the time it is now.
                        for (hour in 1..23) if (now == null || host.today !in days || kotlin.math.abs(now - hour * 60) > 14) Text(host.words.time(hour * 60), Modifier.fillMaxWidth().offset(y = HourHeight * hour - 9.dp).padding(end = 6.dp), fontSize = 11.sp, lineHeight = 18.sp, color = FolioColors.Muted, textAlign = TextAlign.End, maxLines = 1)
                    }
                    if (one != null) { Lane(planned.getValue(one), true, true, one, Modifier.weight(1f), onAdd); Lane(done.getValue(one), true, true, one, Modifier.weight(1f), null) }
                    else days.forEach { day -> Lane(planned.getValue(day) + done.getValue(day), words, false, day, Modifier.weight(1f).testTag("calendar-column-$day"), if (words) onAdd else { on, _ -> onDay(on) }, if (words) null else { { onDay(day) } }) }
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
private fun Lane(items: List<Triple<HourItem, Int, Int>>, words: Boolean, detail: Boolean, day: Int, modifier: Modifier, onFree: ((day: Int, minute: Int) -> Unit)?, onAny: (() -> Unit)? = null) {
    val free by rememberUpdatedState(onFree)
    BoxWithConstraints(modifier.fillMaxHeight().pointerInput(day) { detectTapGestures { at -> free?.invoke(day, (at.y / HourHeight.toPx() * 2).toInt().coerceIn(0, 47) * 30) } }) {
        val width = maxWidth - 3.dp
        DayHours.lay(items, LEAST).forEach { block ->
            val item = block.item; val each = width / block.columns; val height = HourHeight * ((block.to - block.from) / 60f)
            Block(item, words, detail, height, Modifier.offset(x = 2.dp + each * block.column, y = HourHeight * (block.from / 60f)).size(each, height).padding(1.dp), onAny ?: item.onOpen)
        }
    }
}

/** What is planned lies on a soft ground; what was done has a stroke of the accent at its side, as written there. In a week, without [detail], the name has all the room: its place says the time. */
@Composable
private fun Block(item: HourItem, words: Boolean, detail: Boolean, height: Dp, modifier: Modifier, onOpen: () -> Unit) {
    val style = LocalHomeStyle.current; val shape = RoundedCornerShape(8.dp); val label = item.title + ", " + item.time
    Row(modifier.clip(shape).background(if (item.done || item.outside) FolioColors.Surface else style.soft).border(1.dp, if (item.done || item.outside) FolioColors.Hairline else style.soft, shape)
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
