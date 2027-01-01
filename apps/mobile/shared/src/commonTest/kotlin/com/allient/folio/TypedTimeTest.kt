package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TypedTimeTest {
    private fun read(words: String, clock24: Boolean = true) = TypedTime.read(words, clock24)?.let { Triple(it.title, it.minute, it.length) }

    @Test fun aTimeAmongTheWordsIsTakenOutOfThem() {
        assertEquals(Triple("Dentist", 15 * 60, 0), read("Dentist 15:00"))
        assertEquals(Triple("Dentist with Ana", 9 * 60 + 5, 0), read("9:05 Dentist with Ana"))
        assertEquals(Triple("Call Ana about ink", 15 * 60, 0), read("Call Ana at 3pm about ink"))
        assertEquals(Triple("Dentista", 15 * 60 + 30, 0), read("Dentista a las 15:30"))
        assertEquals(Triple("Dentiste", 15 * 60 + 30, 0), read("Dentiste \u00E0 15h30"))
        assertEquals(Triple("Zahnarzt", 15 * 60, 0), read("Zahnarzt um 15 Uhr"))
        assertEquals(Triple("Lunch", 12 * 60, 0), read("Lunch 12 pm")); assertEquals(Triple("Night", 0, 0), read("Night 12am"))
        assertEquals(Triple("15:00", 15 * 60, 0), read("15:00"), "a name is needed")
        assertEquals(Triple("Dentist", 15 * 60, 0), read("Dentist 3:00\u202FPM"))
    }

    @Test fun aRangeSaysWhenItEnds() {
        assertEquals(Triple("Class", 10 * 60, 90), read("Class 10:00-11:30")); assertEquals(Triple("Class", 10 * 60, 90), read("Class 10:00 \u2013 11:30"))
        assertEquals(Triple("Class", 15 * 60, 60), read("Class 3-4pm")); assertEquals(Triple("Class", 11 * 60, 120), read("Class 11-1pm"))
    }

    @Test fun onAClockOfTwelveHoursTheAfternoonIsMeant() {
        assertEquals(15 * 60 + 30, read("Dentist 3:30", clock24 = false)?.second); assertEquals(3 * 60 + 30, read("Dentist at 3:30")?.second); assertNull(read("Dentist 3:30"), "at night nobody plans it")
        assertEquals(8 * 60, read("Class 8:00", clock24 = false)?.second); assertEquals(15 * 60, read("Dentist 15:00", clock24 = false)?.second)
    }

    @Test fun whatIsNoTimeStays() {
        for (words in listOf("Read John 3:16", "Übung 3-4 am Freitag abgeben", "Übung 4 am 12.1. abgeben", "Réviser 1h30", "Study 2h30", "Scale 1:50 drawing", "Übung 4 am Freitag abgeben", "Meeting at 5", "2027 plan")) assertNull(read(words), words)
        assertEquals(Triple("Train", 14 * 60 + 32, 0), read("Train 14:32")); assertEquals(Triple("Standup", 9 * 60, 0), read("9am Standup")); assertEquals(Triple("Standup", 9 * 60, 0), read("9 am Standup", clock24 = false)); assertEquals(Triple("Cours", 8 * 60 + 30, 0), read("Cours 8h30"))
        for (words in listOf("Buy 3 pens", "Room 12", "Study 2h", "Chapter 4-6", "25:00", "10:75", "Ratio 16:9", "12/10/2027", "v1:300", "Flight AB15:00x", "13pm", "")) assertNull(read(words), words)
    }
}
