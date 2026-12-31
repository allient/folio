package com.allient.folio

import org.dmfs.rfc5545.DateTime
import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Reads the events of an iCalendar file (RFC 5545) that fall in a stretch of time. The file comes from somebody's server, so
 * what cannot be read is left out, one event at a time, and every loop has an end.
 */
internal object ICalendar {
    private const val MOST = 10_000
    private const val STEPS = 50_000
    private class Property(val name: String, val parameters: Map<String, String>, val value: String)
    private class Component(val name: String) { val properties = ArrayList<Property>(); val inside = ArrayList<Component>() }

    /** How a calendar turns its clock into moments: a time zone Java knows, or one that only the file describes. */
    private interface Clock { fun instant(local: LocalDateTime): Long; fun local(instant: Long): LocalDateTime }
    private class Zone(private val zone: ZoneId) : Clock {
        override fun instant(local: LocalDateTime) = local.atZone(zone).toInstant().toEpochMilli()
        override fun local(instant: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(instant), zone)
    }
    /** From [start] of the old clock on, what is added to UTC changes from [before] to [offset] seconds. */
    private class Change(val start: LocalDateTime, val before: Int, val offset: Int) { val instant = start.toEpochSecond(ZoneOffset.UTC) - before }
    private class Described(private val changes: List<Change>) : Clock {
        override fun instant(local: LocalDateTime) = (local.toEpochSecond(ZoneOffset.UTC) - (changes.lastOrNull { it.start <= local }?.offset ?: changes.first().before)) * 1000
        override fun local(instant: Long): LocalDateTime = LocalDateTime.ofEpochSecond(instant.floorDiv(1000L), 0, ZoneOffset.ofTotalSeconds(changes.lastOrNull { it.instant <= instant.floorDiv(1000L) }?.offset ?: changes.first().before))
    }
    private class Clocks(private val own: Clock, described: List<Component>) {
        private val described = described.mapNotNull { zone -> runCatching { zone.properties.one("TZID")!!.value to Described(changes(zone)) }.getOrNull() }.toMap()
        fun named(name: String?): Clock = if (name == null) own else zone(name)?.let(::Zone) ?: described[name] ?: Regex("\\((?:UTC|GMT)([+-]\\d{2}:\\d{2})\\).*").matchEntire(name)?.let { match -> runCatching { Zone(ZoneOffset.of(match.groupValues[1])) }.getOrNull() } ?: own
    }

    /** A date, or a moment by its own clock. */
    private class Moment(val allDay: Boolean, val local: LocalDateTime, val clock: Clock) {
        val instant: Long get() = clock.instant(local)
        val key: Long get() = if (allDay) local.toLocalDate().toEpochDay() else instant
    }

    /** At most [most] events. */
    fun events(text: String, calendar: String, from: Instant, to: Instant, zone: ZoneId, most: Int = MOST): List<OutsideEvent> {
        val file = components(text); val clocks = Clocks(Zone(zone), file.filter { it.name == "VTIMEZONE" })
        val components = file.filter { it.name == "VEVENT" }.map { it.properties }
        // One date of a repeating event that was moved or changed comes as an event of its own, naming the date it replaces.
        val replaced = HashMap<String, MutableSet<Long>>()
        for (event in components) event.one("RECURRENCE-ID")?.let { property -> runCatching { moment(property, clocks).key }.getOrNull()?.let { replaced.getOrPut(event.one("UID")?.value.orEmpty()) { HashSet() } += it } }
        return components.asSequence().flatMap { event -> runCatching { occurrences(event, calendar, from, to, zone, clocks, if (event.one("RECURRENCE-ID") != null) emptySet() else replaced[event.one("UID")?.value.orEmpty()].orEmpty()) }.getOrDefault(emptyList()) }.take(most).toList()
    }

    private fun List<Property>.one(name: String) = firstOrNull { it.name == name }

    private fun occurrences(event: List<Property>, calendar: String, from: Instant, to: Instant, zone: ZoneId, clocks: Clocks, replaced: Set<Long>): List<OutsideEvent> {
        if (event.one("STATUS")?.value.equals("CANCELLED", true)) return emptyList()
        val start = moment(event.one("DTSTART") ?: return emptyList(), clocks)
        val length = event.one("DTEND")?.let { moment(it, clocks).key - start.key } ?: event.one("DURATION")?.let { duration(it.value) }?.let { if (start.allDay) it.toDays() else it.toMillis() } ?: if (start.allDay) 1L else 0L
        val title = words(event.one("SUMMARY")?.value).take(CalendarEvent.MAX_TITLE); val place = words(event.one("LOCATION")?.value).take(CalendarEvent.MAX_TITLE)
        val first = if (start.allDay) from.atZone(zone).toLocalDate().toEpochDay() else from.toEpochMilli()
        val last = if (start.allDay) to.atZone(zone).toLocalDate().toEpochDay() else to.toEpochMilli()
        val without = event.filter { it.name == "EXDATE" }.flatMap { dates(it, clocks) }.let { out -> out.mapTo(HashSet()) { it.key }.apply { addAll(replaced) } }
        // Some programs take out a date of an event with an hour by the day alone.
        val withoutDays = if (start.allDay) emptySet() else event.filter { it.name == "EXDATE" }.flatMap { dates(it, clocks) }.filter { it.allDay }.mapTo(HashSet()) { it.local.toLocalDate() }
        val keys = sortedSetOf<Long>()
        fun add(key: Long) { if (key < last && key + length.coerceAtLeast(if (start.allDay) 1 else 0) >= first && key !in without && (withoutDays.isEmpty() || start.clock.local(key).toLocalDate() !in withoutDays)) keys += key }
        add(start.key)
        event.filter { it.name == "RDATE" }.flatMap { dates(it, clocks) }.forEach { add(it.key) }
        for (rule in event.filter { it.name == "RRULE" }) {
            // Counted by the clock of the event, and only then made a moment: a class keeps its hour when the clocks change.
            val dates = RecurrenceRule(until(rule.value, start)).iterator(date(start.local, start.allDay))
            if (!rule.value.contains("COUNT", true)) (if (start.allDay) LocalDate.ofEpochDay(first).atStartOfDay() else start.clock.local(first)).minusSeconds(if (start.allDay) length * 86_400 else length / 1000).minusDays(2).let { if (it > start.local) dates.fastForward(date(it, start.allDay)) }
            var steps = 0
            while (dates.hasNext() && steps++ < STEPS && keys.size < MOST) { val at = local(dates.nextDateTime()); val key = if (start.allDay) at.toLocalDate().toEpochDay() else start.clock.instant(at); if (key >= last) break; add(key) }
        }
        return keys.map { OutsideEvent(calendar, title, place, start.allDay, it, it + length.coerceAtLeast(if (start.allDay) 1 else 0)) }
    }

    private fun date(at: LocalDateTime, allDay: Boolean) = if (allDay) DateTime(at.year, at.monthValue - 1, at.dayOfMonth) else DateTime(at.year, at.monthValue - 1, at.dayOfMonth, at.hour, at.minute, at.second)
    private fun local(at: DateTime): LocalDateTime = LocalDate.of(at.year, at.month + 1, at.dayOfMonth).let { if (at.isAllDay) it.atStartOfDay() else it.atTime(at.hours, at.minutes, at.seconds) }

    /** The end of a rule written as its start is, or the library refuses it: a date for a whole day, otherwise a time of the same clock. */
    private fun until(rule: String, start: Moment) = Regex("UNTIL=([0-9TZ]+)", RegexOption.IGNORE_CASE).replace(rule) { match ->
        val value = match.groupValues[1].uppercase()
        "UNTIL=" + when {
            start.allDay -> value.take(8)
            value.endsWith("Z") -> start.clock.local(LocalDateTime.parse(value.dropLast(1), STAMP).toInstant(ZoneOffset.UTC).toEpochMilli()).format(STAMP)
            else -> if ('T' in value) value else value + "T235959"
        }
    }

    /** When the clocks change in a time zone the file describes (VTIMEZONE), up to 2100. */
    private fun changes(zone: Component): List<Change> = zone.inside.flatMap { part ->
        val start = LocalDateTime.parse(part.properties.one("DTSTART")!!.value.trim().removeSuffix("Z"), STAMP)
        val before = offset(part.properties.one("TZOFFSETFROM")!!.value); val after = offset(part.properties.one("TZOFFSETTO")!!.value)
        val clock = Zone(ZoneOffset.ofTotalSeconds(before))
        val starts = arrayListOf(start)
        part.properties.filter { it.name == "RDATE" }.flatMap { it.value.split(',') }.mapNotNullTo(starts) { runCatching { LocalDateTime.parse(it.trim(), STAMP) }.getOrNull() }
        part.properties.one("RRULE")?.let { rule -> val dates = RecurrenceRule(until(rule.value, Moment(false, start, clock))).iterator(date(start, false)); var steps = 0; while (dates.hasNext() && steps++ < 500) { val at = local(dates.nextDateTime()); if (at.year > 2100) break; starts += at } }
        starts.map { Change(it, before, after) }
    }.sortedBy { it.start }.ifEmpty { error("no clock") }

    private fun offset(value: String): Int = ZoneOffset.of(value.trim()).totalSeconds

    private fun dates(property: Property, clocks: Clocks) = property.value.split(',').mapNotNull { runCatching { moment(Property(property.name, property.parameters, it.substringBefore('/')), clocks) }.getOrNull() }

    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private fun moment(property: Property, clocks: Clocks): Moment {
        val value = property.value.trim().uppercase()
        if ('T' !in value) return Moment(true, LocalDate.parse(value.take(8), DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(), Zone(ZoneOffset.UTC))
        return Moment(false, LocalDateTime.parse(value.removeSuffix("Z"), STAMP), if (value.endsWith("Z")) Zone(ZoneOffset.UTC) else clocks.named(property.parameters["TZID"]))
    }

    /** A time zone by its usual name, one with a prefix some programs add, or Windows' own name for it (Outlook). */
    internal fun zone(name: String): ZoneId? = runCatching { ZoneId.of(name) }.getOrNull()
        ?: listOf(3, 2).firstNotNullOfOrNull { parts -> name.split('/').takeLast(parts).takeIf { it.size == parts }?.let { runCatching { ZoneId.of(it.joinToString("/")) }.getOrNull() } }
        ?: runCatching { android.icu.util.TimeZone.getIDForWindowsID(name, null)?.let(ZoneId::of) }.getOrNull()

    private fun duration(value: String): Duration? = Regex("([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?").matchEntire(value.trim().uppercase())?.groupValues?.let { part ->
        fun of(index: Int) = part[index].toLongOrNull() ?: 0L
        if (part[1] == "-") null else Duration.ofDays(of(2) * 7 + of(3)).plusHours(of(4)).plusMinutes(of(5)).plusSeconds(of(6))
    }

    private fun words(value: String?) = value.orEmpty().replace(Regex("\\\\(.)")) { if (it.groupValues[1].equals("n", true)) " " else it.groupValues[1] }.replace(Regex("\\s+"), " ").trim()

    /** What the calendar holds: its events and time zones, with what is inside each (alarms, summer time). */
    private fun components(text: String): List<Component> {
        val found = ArrayList<Component>(); val open = ArrayList<Component>()
        // A long line goes on in the next one, which then starts with a space.
        for (line in text.replace(Regex("\\r?\\n[ \\t]"), "").lineSequence()) {
            val property = property(line) ?: continue
            when (property.name) {
                "BEGIN" -> open += Component(property.value.trim().uppercase())
                "END" -> { val done = open.removeLastOrNull() ?: continue; if (done.name == "VEVENT" || done.name == "VTIMEZONE") found += done else open.lastOrNull()?.inside?.add(done) }
                else -> open.lastOrNull()?.properties?.add(property)
            }
        }
        return found
    }

    private fun property(line: String): Property? {
        var quoted = false
        val colon = line.indices.firstOrNull { if (line[it] == '"') quoted = !quoted; line[it] == ':' && !quoted } ?: return null
        val parts = line.substring(0, colon).split(';')
        return Property(parts[0].substringAfterLast('.').uppercase(), parts.drop(1).associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").trim('"') }, line.substring(colon + 1))
    }
}
