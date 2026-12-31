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
import java.util.TimeZone

/**
 * Reads the events of an iCalendar file (RFC 5545) that fall in a stretch of time. The file comes from somebody's server, so
 * what cannot be read is left out, one event at a time, and every loop has an end.
 */
internal object ICalendar {
    private const val MOST = 2_000
    private class Property(val name: String, val parameters: Map<String, String>, val value: String)
    /** A date, or a moment in its own time zone. */
    private class Moment(val allDay: Boolean, val local: LocalDateTime, val zone: ZoneId) {
        val instant: Long get() = local.atZone(zone).toInstant().toEpochMilli()
        val key: Long get() = if (allDay) local.toLocalDate().toEpochDay() else instant
    }

    fun events(text: String, calendar: String, from: Instant, to: Instant, zone: ZoneId): List<OutsideEvent> {
        val components = components(text)
        // One date of a repeating event that was moved or changed comes as an event of its own, naming the date it replaces.
        val replaced = HashMap<String, MutableSet<Long>>()
        for (event in components) event.one("RECURRENCE-ID")?.let { property -> runCatching { moment(property, zone).key }.getOrNull()?.let { replaced.getOrPut(event.one("UID")?.value.orEmpty()) { HashSet() } += it } }
        return components.flatMap { event -> runCatching { occurrences(event, calendar, from, to, zone, if (event.one("RECURRENCE-ID") != null) emptySet() else replaced[event.one("UID")?.value.orEmpty()].orEmpty()) }.getOrDefault(emptyList()) }
    }

    private fun List<Property>.one(name: String) = firstOrNull { it.name == name }

    private fun occurrences(event: List<Property>, calendar: String, from: Instant, to: Instant, zone: ZoneId, replaced: Set<Long>): List<OutsideEvent> {
        if (event.one("STATUS")?.value.equals("CANCELLED", true)) return emptyList()
        val start = moment(event.one("DTSTART") ?: return emptyList(), zone)
        val length = event.one("DTEND")?.let { moment(it, zone).key - start.key } ?: event.one("DURATION")?.let { duration(it.value) }?.let { if (start.allDay) it.toDays() else it.toMillis() } ?: if (start.allDay) 1L else 0L
        val title = words(event.one("SUMMARY")?.value).take(CalendarEvent.MAX_TITLE); val place = words(event.one("LOCATION")?.value).take(CalendarEvent.MAX_TITLE)
        val first = if (start.allDay) from.atZone(zone).toLocalDate().toEpochDay() else from.toEpochMilli()
        val last = if (start.allDay) to.atZone(zone).toLocalDate().toEpochDay() else to.toEpochMilli()
        val without = event.filter { it.name == "EXDATE" }.flatMap { dates(it, zone) }.mapTo(HashSet()) { it.key }.apply { addAll(replaced) }
        val keys = sortedSetOf<Long>()
        fun add(key: Long) { if (key < last && key + length.coerceAtLeast(if (start.allDay) 1 else 0) >= first && key !in without) keys += key }
        add(start.key)
        event.filter { it.name == "RDATE" }.flatMap { dates(it, zone) }.forEach { add(it.key) }
        for (rule in event.filter { it.name == "RRULE" }) {
            val on = start.local
            val origin = if (start.allDay) DateTime(on.year, on.monthValue - 1, on.dayOfMonth) else DateTime(TimeZone.getTimeZone(start.zone), on.year, on.monthValue - 1, on.dayOfMonth, on.hour, on.minute, on.second)
            val dates = RecurrenceRule(until(rule.value, start)).iterator(origin)
            fun key(at: DateTime) = if (start.allDay) LocalDate.of(at.year, at.month + 1, at.dayOfMonth).toEpochDay() else at.timestamp
            var steps = 0
            while (dates.hasNext() && steps++ < 50_000 && keys.size < MOST) { val key = key(dates.nextDateTime()); if (key >= last) break; add(key) }
        }
        return keys.map { OutsideEvent(calendar, title, place, start.allDay, it, it + length.coerceAtLeast(if (start.allDay) 1 else 0)) }
    }

    /** The end of a rule written as its start is, or the library refuses it: a date for a whole day, otherwise a moment in UTC. */
    private fun until(rule: String, start: Moment) = Regex("UNTIL=([0-9TZ]+)", RegexOption.IGNORE_CASE).replace(rule) { match ->
        val value = match.groupValues[1].uppercase()
        "UNTIL=" + when {
            start.allDay -> value.take(8)
            value.endsWith("Z") -> value
            else -> LocalDateTime.parse(if ('T' in value) value else value + "T235959", STAMP).atZone(start.zone).withZoneSameInstant(ZoneOffset.UTC).format(STAMP) + "Z"
        }
    }

    private fun dates(property: Property, zone: ZoneId) = property.value.split(',').mapNotNull { runCatching { moment(Property(property.name, property.parameters, it.substringBefore('/')), zone) }.getOrNull() }

    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private fun moment(property: Property, zone: ZoneId): Moment {
        val value = property.value.trim().uppercase()
        if ('T' !in value) return Moment(true, LocalDate.parse(value.take(8), DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(), ZoneOffset.UTC)
        return Moment(false, LocalDateTime.parse(value.removeSuffix("Z"), STAMP), if (value.endsWith("Z")) ZoneOffset.UTC else property.parameters["TZID"]?.let(::zone) ?: zone)
    }

    /** A time zone by its usual name, one with a prefix some programs add, or Windows' own name for it (Outlook). */
    internal fun zone(name: String): ZoneId? = runCatching { ZoneId.of(name) }.getOrNull()
        ?: name.split('/').takeLast(2).takeIf { it.size == 2 }?.let { runCatching { ZoneId.of(it.joinToString("/")) }.getOrNull() }
        ?: runCatching { android.icu.util.TimeZone.getIDForWindowsID(name, null)?.let(ZoneId::of) }.getOrNull()

    private fun duration(value: String): Duration? = Regex("([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?").matchEntire(value.trim().uppercase())?.groupValues?.let { part ->
        fun of(index: Int) = part[index].toLongOrNull() ?: 0L
        if (part[1] == "-") null else Duration.ofDays(of(2) * 7 + of(3)).plusHours(of(4)).plusMinutes(of(5)).plusSeconds(of(6))
    }

    private fun words(value: String?) = value.orEmpty().replace(Regex("\\\\(.)")) { if (it.groupValues[1].equals("n", true)) " " else it.groupValues[1] }.replace(Regex("\\s+"), " ").trim()

    /** The properties of each VEVENT, without those of the alarms in it. */
    private fun components(text: String): List<List<Property>> {
        val events = ArrayList<List<Property>>(); val inside = ArrayList<String>(); var current: MutableList<Property>? = null
        // A long line goes on in the next one, which then starts with a space.
        for (line in text.replace(Regex("\\r?\\n[ \\t]"), "").lineSequence()) {
            val property = property(line) ?: continue
            when (property.name) {
                "BEGIN" -> { inside += property.value.uppercase(); if (inside.last() == "VEVENT") current = ArrayList() }
                "END" -> { if (inside.removeLastOrNull() == "VEVENT") { current?.let(events::add); current = null } }
                else -> if (inside.lastOrNull() == "VEVENT") current?.add(property)
            }
        }
        return events
    }

    private fun property(line: String): Property? {
        var quoted = false
        val colon = line.indices.firstOrNull { if (line[it] == '"') quoted = !quoted; line[it] == ':' && !quoted } ?: return null
        val parts = line.substring(0, colon).split(';')
        return Property(parts[0].substringAfterLast('.').uppercase(), parts.drop(1).associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").trim('"') }, line.substring(colon + 1))
    }
}
