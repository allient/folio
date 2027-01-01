package com.allient.folio

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.xml.parsers.DocumentBuilderFactory

/** Says why, never where: an address or a name would end up in a report. */
internal class CalDavException(val problem: CalendarProblem) : IOException("Calendar: $problem")

/**
 * Reads calendars from a CalDAV server (RFC 4791): PROPFIND and REPORT only, so nothing there can be changed. The password goes
 * only over https and only to the server the person named or another one of the same domain (iCloud answers from a second one).
 */
internal class CalDav(address: String, user: String, password: String, private val allowHttp: Boolean = false) {
    class Found(val url: String, val name: String, val colour: Int?, val version: String)

    private val start: HttpUrl = (if ("://" in address) address.trim() else "https://${address.trim()}").toHttpUrlOrNull() ?: throw CalDavException(CalendarProblem.NotFound)
    private val login = Credentials.basic(user, password, Charsets.UTF_8)

    /** The calendars with events, from no more than the server's address. */
    fun calendars(): List<Found> {
        var problem = CalendarProblem.NotFound
        val tries = if (start.encodedPath == "/") listOf(start.resolve("/.well-known/caldav")!!, start, start.resolve("/caldav/")!!) else listOf(start)
        for (url in tries) try {
            val here = propfind(url, 0, "<d:resourcetype/><d:current-user-principal/><c:calendar-home-set/>")
            if (here.any { it.calendar }) return list(url, 0)
            val home = here.firstNotNullOfOrNull { it.link("calendar-home-set") }
                ?: here.firstNotNullOfOrNull { it.link("current-user-principal") }?.let { principal -> propfind(principal, 0, "<c:calendar-home-set/>").firstNotNullOfOrNull { it.link("calendar-home-set") } } ?: continue
            return list(home, 1)
        } catch (error: CalDavException) {
            // The server answered, so what it says counts more than an address that is not there.
            if (error.problem != CalendarProblem.NotFound) problem = error.problem
            // A password that was refused is not tried again: some servers lock the account after a few times.
            if (error.problem == CalendarProblem.Offline || error.problem == CalendarProblem.Unsafe || error.problem == CalendarProblem.Password) break
        }
        throw CalDavException(problem)
    }

    private fun list(home: HttpUrl, depth: Int) = propfind(home, depth, "<d:resourcetype/><d:displayname/><a:calendar-color/><s:getctag/><c:supported-calendar-component-set/>").filter { it.calendar && it.events }
        .map { Found(it.url.toString(), it.text("displayname").ifBlank { it.url.pathSegments.last { part -> part.isNotEmpty() } }, colour(it.text("calendar-color")), it.text("getctag")) }

    /** The iCalendar files with something between [from] and [to]. */
    fun events(calendar: String, from: Instant, to: Instant): List<String> {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        val url = calendar.toHttpUrlOrNull() ?: throw CalDavException(CalendarProblem.NotFound)
        val answers = ask(url, "REPORT", 1, """<c:calendar-query $NAMES><d:prop><c:calendar-data/></d:prop><c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VEVENT"><c:time-range start="${stamp.format(from)}" end="${stamp.format(to)}"/></c:comp-filter></c:comp-filter></c:filter></c:calendar-query>""")
        // The server had more than it sends at once: each half on its own.
        if (answers.any { it.cut }) {
            val half = Duration.between(from, to).dividedBy(2)
            if (half < Duration.ofDays(1)) throw CalDavException(CalendarProblem.Other)
            return (events(calendar, from, from + half) + events(calendar, from + half, to)).distinct()
        }
        return answers.map { it.text("calendar-data") }.filter { it.isNotBlank() }
    }

    private fun propfind(url: HttpUrl, depth: Int, wanted: String) = ask(url, "PROPFIND", depth, "<d:propfind $NAMES><d:prop>$wanted</d:prop></d:propfind>")

    private fun ask(first: HttpUrl, method: String, depth: Int, body: String): List<Answer> {
        var url = first
        repeat(6) {
            if (!trusted(url)) throw CalDavException(CalendarProblem.Unsafe)
            val request = Request.Builder().url(url).header("Authorization", login).header("Depth", depth.toString()).header("User-Agent", "Folio")
                .method(method, """<?xml version="1.0" encoding="utf-8"?>$body""".toRequestBody("application/xml; charset=utf-8".toMediaType())).build()
            try {
                HTTP.newCall(request).execute().use { response ->
                    when (response.code) {
                        207 -> {
                            val source = response.body!!.source()
                            if (source.request(LARGEST + 1)) throw CalDavException(CalendarProblem.Other)
                            return answers(url, source.readByteArray())
                        }
                        301, 302, 303, 307, 308 -> url = response.header("Location")?.let(url::resolve) ?: throw CalDavException(CalendarProblem.Other)
                        // A server that takes no password in this way did not refuse this one.
                        401 -> throw CalDavException(if (response.headers("WWW-Authenticate").let { ways -> ways.isEmpty() || ways.any { it.startsWith("Basic", true) } }) CalendarProblem.Password else CalendarProblem.Other)
                        403, 404, 405, 410, 501 -> throw CalDavException(CalendarProblem.NotFound)
                        else -> throw CalDavException(if (response.code in 200..299) CalendarProblem.NotFound else CalendarProblem.Other)
                    }
                }
            } catch (error: CalDavException) { throw error } catch (error: SSLException) { throw CalDavException(CalendarProblem.Unsafe) } catch (error: IOException) { throw CalDavException(CalendarProblem.Offline) }
        }
        throw CalDavException(CalendarProblem.Other)
    }

    private fun trusted(url: HttpUrl) = (url.isHttps || allowHttp) && (url.host == start.host || (start.topPrivateDomain() != null && url.topPrivateDomain() == start.topPrivateDomain()))

    /** What a server says about one address: only the properties it could give. */
    private inner class Answer(val url: HttpUrl, private val properties: List<Element>, val cut: Boolean) {
        private fun of(name: String) = properties.firstOrNull { it.localName == name }
        fun text(name: String) = of(name)?.textContent?.trim().orEmpty()
        fun link(name: String) = of(name)?.all("href")?.firstOrNull()?.textContent?.trim()?.let(url::resolve)
        val calendar get() = of("resourcetype")?.all("calendar")?.isNotEmpty() == true
        /** A list of tasks is a calendar too; one that does not say what it holds may have events. */
        val events get() = of("supported-calendar-component-set")?.all("comp")?.let { kinds -> kinds.isEmpty() || kinds.any { it.getAttribute("name").equals("VEVENT", true) } } ?: true
    }

    private fun answers(base: HttpUrl, bytes: ByteArray): List<Answer> {
        // No answer has a document type, and one could name files or grow without end.
        if (bytes.toString(Charsets.ISO_8859_1).replace("\u0000", "").contains("<!DOCTYPE", true)) throw CalDavException(CalendarProblem.Other)
        val root = try { DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(bytes.inputStream()).documentElement } catch (_: org.xml.sax.SAXException) { throw CalDavException(CalendarProblem.Other) } catch (_: StackOverflowError) { throw CalDavException(CalendarProblem.Other) }
        return root.all("response").mapNotNull { response ->
            val url = response.children("href").firstOrNull()?.textContent?.trim()?.let(base::resolve) ?: return@mapNotNull null
            val good = response.children("propstat").filter { part -> part.children("status").firstOrNull()?.textContent?.split(' ')?.getOrNull(1)?.startsWith("2") != false }
            Answer(url, good.flatMap { it.children("prop") }.flatMap { it.children(null) }, response.children("status").firstOrNull()?.textContent?.contains(" 507") == true)
        }
    }

    private fun Element.children(name: String?): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) }.filter { it.nodeType == Node.ELEMENT_NODE && (name == null || it.localName == name) }.map { it as Element }
    private fun Element.all(name: String): List<Element> = getElementsByTagNameNS("*", name).let { list -> (0 until list.length).map { list.item(it) as Element } }

    companion object {
        private const val LARGEST = 8L * 1024 * 1024
        private const val NAMES = """xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:s="http://calendarserver.org/ns/" xmlns:a="http://apple.com/ns/ical/""""
        private val HTTP by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()
        }

        /** "#RRGGBB" or "#RRGGBBAA". */
        internal fun colour(text: String): Int? = Regex("#([0-9a-fA-F]{6})(?:[0-9a-fA-F]{2})?").matchEntire(text.trim())?.let { (0xFF000000 or it.groupValues[1].toLong(16)).toInt() }
    }
}
