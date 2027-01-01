package com.allient.folio

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assume.assumeTrue
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CalDavTest {
    private fun answer(body: String) = MockResponse().setResponseCode(207).setBody("""<?xml version="1.0"?><D:multistatus xmlns:D="DAV:" xmlns:C="urn:ietf:params:xml:ns:caldav" xmlns:A="http://apple.com/ns/ical/">$body</D:multistatus>""")
    private fun item(href: String, prop: String) = "<D:response><D:href>$href</D:href><D:propstat><D:prop>$prop</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat><D:propstat><D:prop><D:displayname>Not there</D:displayname></D:prop><D:status>HTTP/1.1 404 Not Found</D:status></D:propstat></D:response>"
    private fun <T> server(reply: (RecordedRequest) -> MockResponse, use: (MockWebServer, CalDav) -> T): T = MockWebServer().use { server ->
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = reply(request) }
        server.start(); use(server, CalDav(server.url("/").toString(), "me", "secret", allowHttp = true))
    }
    private fun problem(reply: (RecordedRequest) -> MockResponse) = server(reply) { _, dav -> assertFailsWith<CalDavException> { dav.calendars() }.problem }

    @Test fun theCalendarsAreFoundFromTheServersAddressAlone() = server({ request ->
        when (request.path) {
            "/" -> MockResponse().setResponseCode(405)
            "/.well-known/caldav" -> MockResponse().setResponseCode(301).setHeader("Location", "/dav/")
            "/dav/" -> answer(item("/dav/", "<D:current-user-principal><D:href>/people/me/</D:href></D:current-user-principal>"))
            "/people/me/" -> answer(item("/people/me/", "<C:calendar-home-set><D:href>/home/me/</D:href></C:calendar-home-set>"))
            "/home/me/" -> answer(item("/home/me/", "<D:resourcetype><D:collection/></D:resourcetype>") +
                item("/home/me/work/", "<D:resourcetype><D:collection/><C:calendar/></D:resourcetype><D:displayname>Work &amp; exams</D:displayname><A:calendar-color>#AA00CCFF</A:calendar-color>") +
                item("/home/me/tasks/", "<D:resourcetype><C:calendar/></D:resourcetype><C:supported-calendar-component-set><C:comp name=\"VTODO\"/></C:supported-calendar-component-set>"))
            else -> MockResponse().setResponseCode(404)
        }
    }) { server, dav ->
        val found = dav.calendars().single()
        assertEquals("Work & exams", found.name); assertEquals(server.url("/home/me/work/").toString(), found.url); assertEquals(0xFFAA00CC.toInt(), found.colour)
    }

    @Test fun aRefusalSaysWhy() {
        var asked = 0
        assertEquals(CalendarProblem.Password, problem { asked++; MockResponse().setResponseCode(401) }); assertEquals(1, asked, "a refused password is not tried again")
        assertEquals(CalendarProblem.NotFound, problem { MockResponse().setResponseCode(404) })
        assertEquals(CalendarProblem.NotFound, problem { MockResponse().setBody("<html>Hello</html>") })
        assertEquals(CalendarProblem.Other, problem { answer("<broken") })
        assertEquals(CalendarProblem.Other, problem { MockResponse().setResponseCode(207).setBody("<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/hosts\">]><a>&b;</a>") })
        assertEquals(CalendarProblem.Offline, assertFailsWith<CalDavException> { CalDav("http://127.0.0.1:9/", "a", "b", allowHttp = true).calendars() }.problem)
    }

    @Test fun anAnswerThatWasCutIsAskedForInHalves() = server({ request ->
        val start = Regex("time-range start=\"(\\d{8})").find(request.body.readUtf8())!!.groupValues[1]
        if (request.sequenceNumber == 0) answer(item("/c/1.ics", "<C:calendar-data>one</C:calendar-data>") + "<D:response><D:href>/c/</D:href><D:status>HTTP/1.1 507 Insufficient Storage</D:status></D:response>")
        else answer(item("/c/1.ics", "<C:calendar-data>both</C:calendar-data>") + item("/c/$start.ics", "<C:calendar-data>$start</C:calendar-data>"))
    }) { server, dav ->
        assertEquals(listOf("both", "20270101", "20270111"), dav.events(server.url("/c/").toString(), Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-01-21T00:00:00Z")))
    }

    @Test fun aServerThatTakesNoPasswordThisWayIsNotAWrongPassword() =
        assertEquals(CalendarProblem.Other, problem { MockResponse().setResponseCode(401).setHeader("WWW-Authenticate", "Digest realm=\"a\"") })

    @Test fun thePasswordGoesNowhereElse() {
        MockWebServer().use { other ->
            other.start()
            // The same machine by another name is another server.
            assertEquals(CalendarProblem.Unsafe, problem { MockResponse().setResponseCode(302).setHeader("Location", other.url("/").newBuilder().host("127.0.0.1").build().toString()) })
            assertEquals(CalendarProblem.Unsafe, problem { answer(item("/", "<C:calendar-home-set><D:href>https://elsewhere.example/</D:href></C:calendar-home-set>")) })
            assertEquals(0, other.requestCount)
        }
        assertEquals(CalendarProblem.Unsafe, assertFailsWith<CalDavException> { CalDav("http://dav.example.com", "a", "b").calendars() }.problem, "never without https")
        assertEquals(CalendarProblem.NotFound, assertFailsWith<CalDavException> { CalDav("not an address", "a", "b") }.problem)
    }

    /** Against a real server, when one is named: FOLIO_CALDAV="http://localhost:5232 user password". */
    @Test fun aRealServer() {
        val (address, user, password) = System.getenv("FOLIO_CALDAV")?.split(' ')?.takeIf { it.size == 3 } ?: return assumeTrue(false)
        val dav = CalDav(address, user, password, allowHttp = true)
        val calendars = dav.calendars(); assertEquals(listOf("University"), calendars.map { it.name })
        val from = Instant.parse("2026-12-01T00:00:00Z"); val to = Instant.parse("2027-02-01T00:00:00Z")
        val events = dav.events(calendars.single().url, from, to).flatMap { ICalendar.events(it, "c", from, to, ZoneId.of("America/Bogota")) }
        assertEquals(mapOf("Anatomy class" to 4, "Final exam" to 1), events.groupingBy { it.title }.eachCount())
        assertEquals(CalendarProblem.Password, assertFailsWith<CalDavException> { CalDav(address, user, "wrong", allowHttp = true).calendars() }.problem)
    }
}
