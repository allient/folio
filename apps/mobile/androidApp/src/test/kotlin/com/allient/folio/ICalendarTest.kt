package com.allient.folio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ICalendarTest {
    private val bogota = ZoneId.of("America/Bogota")
    private fun read(event: String, from: String = "2027-01-01T00:00:00Z", to: String = "2027-12-31T00:00:00Z", zone: ZoneId = bogota) =
        ICalendar.events("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n${event.trimIndent().trim().replace("\n", "\r\n")}\r\nEND:VCALENDAR\r\n", "c", Instant.parse(from), Instant.parse(to), zone)
    private fun event(lines: String) = "BEGIN:VEVENT\nUID:1\nSUMMARY:Exam\n$lines\nEND:VEVENT"
    private fun starts(events: List<OutsideEvent>) = events.map { if (it.allDay) LocalDate.ofEpochDay(it.start).toString() else Instant.ofEpochMilli(it.start).toString() }

    @Test fun oneEventWithItsWordsAndTimes() {
        val read = read("BEGIN:VEVENT\nUID:1\nSUMMARY;LANGUAGE=en:Maths\\, part 2\\nin the big\n  hall\nLOCATION:Room \\; 4\nDTSTART;TZID=Europe/Madrid:20270615T090000\nDURATION:PT1H30M\nBEGIN:VALARM\nSUMMARY:Alarm\nTRIGGER:-PT15M\nEND:VALARM\nEND:VEVENT").single()
        assertEquals("Maths, part 2 in the big hall", read.title); assertEquals("Room ; 4", read.place)
        assertEquals("2027-06-15T07:00:00Z", Instant.ofEpochMilli(read.start).toString()); assertEquals(90 * 60_000L, read.end - read.start)
    }

    @Test fun aTimeWithoutZoneIsTheDevicesAndADateIsAWholeDay() {
        assertEquals(listOf("2027-03-01T13:00:00Z"), starts(read(event("DTSTART:20270301T080000\nDTEND:20270301T090000"))))
        val day = read(event("DTSTART;VALUE=DATE:20270301\nDTEND;VALUE=DATE:20270303")).single()
        assertTrue(day.allDay); assertEquals(LocalDate.of(2027, 3, 1).toEpochDay(), day.start); assertEquals(2, day.end - day.start)
        assertEquals(1, read(event("DTSTART;VALUE=DATE:20270301")).single().let { it.end - it.start })
    }

    @Test fun aClassKeepsItsHourWhenTheClocksChange() = assertEquals(listOf("2027-03-22T08:00:00Z", "2027-03-29T07:00:00Z", "2027-04-05T07:00:00Z"),
        starts(read(event("DTSTART;TZID=Europe/Madrid:20270322T090000\nDTEND;TZID=Europe/Madrid:20270322T100000\nRRULE:FREQ=WEEKLY;COUNT=3"))))

    @Test fun whatRepeatsFollowsItsRule() {
        assertEquals(listOf("2027-01-29", "2027-02-26", "2027-03-26"), starts(read(event("DTSTART;VALUE=DATE:20270129\nRRULE:FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20270401T000000Z"))))
        assertEquals(listOf("2027-01-04T15:00:00Z", "2027-01-06T15:00:00Z", "2027-01-08T15:00:00Z"), starts(read(event("DTSTART:20270104T100000\nRRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR;UNTIL=20270108"))))
        assertEquals(listOf("2027-05-20"), starts(read(event("DTSTART;VALUE=DATE:19800520\nRRULE:FREQ=YEARLY"))), "a birthday from long ago")
        assertEquals(listOf("2027-01-04", "2027-01-09"), starts(read(event("DTSTART;VALUE=DATE:20270104\nRDATE;VALUE=DATE:20270109"))))
    }

    @Test fun datesTakenOutMovedOrCancelledAreRespected() {
        val series = "BEGIN:VEVENT\nUID:1\nSUMMARY:Class\nDTSTART;TZID=America/Bogota:20270104T100000\nRRULE:FREQ=DAILY;COUNT=4\nEXDATE;TZID=America/Bogota:20270105T100000\nEND:VEVENT\n"
        assertEquals(listOf("2027-01-04T15:00:00Z", "2027-01-06T15:00:00Z", "2027-01-07T15:00:00Z"), starts(read(series)))
        val moved = "BEGIN:VEVENT\nUID:1\nSUMMARY:Class, later\nRECURRENCE-ID:20270106T150000Z\nDTSTART;TZID=America/Bogota:20270106T180000\nEND:VEVENT"
        assertEquals(setOf("2027-01-04T15:00:00Z", "2027-01-07T15:00:00Z", "2027-01-06T23:00:00Z"), starts(read(series + moved)).toSet())
        assertEquals(listOf("2027-01-04T15:00:00Z", "2027-01-07T15:00:00Z"), starts(read(series + moved.replace("END:VEVENT", "STATUS:CANCELLED\nEND:VEVENT"))))
    }

    private val described = "BEGIN:VTIMEZONE\nTZID:Custom\nBEGIN:STANDARD\nDTSTART:19701025T030000\nTZOFFSETFROM:+0200\nTZOFFSETTO:+0100\nRRULE:FREQ=YEARLY;BYDAY=-1SU;BYMONTH=10\nEND:STANDARD\nBEGIN:DAYLIGHT\nDTSTART:19700329T020000\nTZOFFSETFROM:+0100\nTZOFFSETTO:+0200\nRRULE:FREQ=YEARLY;BYDAY=-1SU;BYMONTH=3\nEND:DAYLIGHT\nEND:VTIMEZONE\n"
    @Test fun aTimeZoneTheFileDescribesIsRead() {
        assertEquals(listOf("2027-03-01T08:00:00Z"), starts(read(described + event("DTSTART;TZID=Custom:20270301T090000"))))
        assertEquals(listOf("2027-03-22T08:00:00Z", "2027-03-29T07:00:00Z", "2027-04-05T07:00:00Z"), starts(read(described + event("DTSTART;TZID=Custom:20270322T090000\nRRULE:FREQ=WEEKLY;UNTIL=20270405T070000Z"))))
        assertEquals(listOf("2027-03-01T12:00:00Z"), starts(read(event("DTSTART;TZID=/mozilla.org/20050126_1/America/Argentina/Buenos_Aires:20270301T090000"))))
        assertEquals(listOf("2027-03-01T08:00:00Z"), starts(read(event("DTSTART;TZID=\"(UTC+01:00) Madrid\":20270301T090000"))))
        assertEquals(listOf("2027-07-01T07:00:00Z"), starts(read(described.replace("Custom", "(UTC+01:00) Madrid") + event("DTSTART;TZID=\"(UTC+01:00) Madrid\":20270701T090000"))), "with its summer time")
    }

    @Test fun whatRepeatsOftenIsNotCutShort() {
        assertEquals(48 * 9, read(event("DTSTART:20200101T000000Z\nRRULE:FREQ=MINUTELY;INTERVAL=30"), to = "2027-01-10T00:00:00Z").size)
        assertEquals(24 * 200, read(event("DTSTART:20270101T000000Z\nRRULE:FREQ=HOURLY"), to = "2027-07-20T00:00:00Z").size)
        assertEquals(2, read(event("DTSTART:20270104T100000\nRRULE:FREQ=DAILY;COUNT=3\nEXDATE;VALUE=DATE:20270105")).size, "a date taken out by its day")
        assertEquals(7, ICalendar.events("BEGIN:VCALENDAR\n" + (event("DTSTART:20270101T000000Z\nRRULE:FREQ=SECONDLY") + "\n").repeat(1000), "c", Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-12-31T00:00:00Z"), bogota, 7).size)
    }

    @Test fun onlyWhatFallsInTheStretchIsRead() {
        assertTrue(read(event("DTSTART:20261231T100000Z\nDTEND:20261231T110000Z")).isEmpty())
        assertEquals(1, read(event("DTSTART:20261231T230000Z\nDTEND:20270101T010000Z")).size, "it is still going on")
        assertEquals(364, read(event("DTSTART:20200101T100000Z\nRRULE:FREQ=DAILY")).size, "the last day ends before it")
    }

    @Test fun whatCannotBeReadTakesNothingElseWithIt() {
        val good = event("DTSTART:20270301T080000Z")
        for (bad in listOf(event("DTSTART:nonsense"), event("RRULE:FREQ=DAILY"), event("DTSTART:20270301T080000Z\nRRULE:FREQ=NEVER"), "BEGIN:VEVENT\nDTSTART", "END:VEVENT\nEND:VEVENT", event("DTSTART;TZID=\"Nowhere/At all\":20270301T080000Z")))
            assertTrue(read("$bad\n$good").any { it.title == "Exam" }, bad)
        assertTrue(read(event("DTSTART:20200101T000000Z\nRRULE:FREQ=SECONDLY")).size <= 10_001)
    }
}
