package com.allient.folio.link

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val SITE = "https://folio.example"

/** A tablet that shows notes, without Android. */
internal class FakeTablet(testing: Boolean = false) : ViewerSide, Closeable {
    val server = ViewServer(this, 0, SITE, testing) { "<p>app</p>".toByteArray() }.apply { start() }
    val events = CopyOnWriteArrayList<String>()
    @Volatile var agree = true
    @Volatile var title = "First"
    var code = ""
    val books = CopyOnWriteArrayList<ByteArray>()
    val temporary: File = File.createTempFile("book", null)
    override val name = "Tablet"
    override fun approve(name: String, code: String, gone: () -> Boolean): Boolean { this.code = code; events += "asked $name"; return agree }
    override fun blocked() { events += "blocked" }
    override fun watching(name: String) { events += "watching" }
    override fun left(name: String) { events += "left" }
    override fun news() = listOf(ViewReply(ViewReply.NOTE, title.toByteArray()))
    override fun answer(ask: Int, body: ByteArray) = if (ask == ViewAsk.PDF) ViewReply(ViewReply.PDF, ByteArray(200_000) { it.toByte() }) else ViewReply(ViewReply.NONE)
    override fun expectBook(name: String, size: Long): File? { events += "book $name $size"; return if (size > 100_000) null else temporary }
    override fun takeBook(file: File): Boolean { books += file.readBytes(); return true }
    override fun expectFile(about: String, size: Long): File? { events += "file $about $size"; return temporary }
    override fun takeFile(about: String, file: File): Int { books += file.readBytes(); return 2 }
    override fun close() { server.close(); temporary.delete() }
}

/** The browser's part of a WebSocket. */
internal class FakeBrowser(port: Int, origin: String = SITE, name: String = "Chrome") : Closeable {
    private val socket = Socket("127.0.0.1", port).apply { soTimeout = 5000 }
    private val source = DataInputStream(socket.getInputStream().buffered())
    val status: String
    lateinit var shake: Handshake

    init {
        socket.getOutputStream().write("GET /link HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: $origin\r\nUpgrade: websocket\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n".toByteArray())
        val head = StringBuilder(); while (!head.endsWith("\r\n\r\n")) { val next = source.read(); if (next < 0) break; head.append(next.toChar()) }
        status = head.toString()
        if ("101" in status) shake = Handshake.asComputer(input, output, Handshake.VIEW_MAGIC, name, emptyList())
    }

    private val input get() = object : InputStream() {
        private var left = 0
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 255 }
        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            while (left == 0) {
                val kind = source.read(); if (kind < 0) return -1
                left = when (val short = source.readUnsignedByte()) { 126 -> source.readUnsignedShort(); 127 -> source.readLong().toInt(); else -> short }
                if (kind and 15 != 2) { source.skipBytes(left); left = 0 }
            }
            return source.read(target, offset, minOf(length, left)).also { left -= it }
        }
    }
    private val output get() = object : OutputStream() {
        private val waiting = ByteArrayOutputStream()
        override fun write(byte: Int) = waiting.write(byte)
        override fun flush() {
            // In two frames, as a browser may.
            val bytes = waiting.toByteArray(); waiting.reset()
            if (bytes.isEmpty()) return
            frame(2, bytes.copyOf(1)); frame(128, bytes.copyOfRange(1, bytes.size))
        }
        private fun frame(kind: Int, bytes: ByteArray) {
            val mask = byteArrayOf(1, 2, 3, 4)
            val size = if (bytes.size < 126) byteArrayOf((128 or bytes.size).toByte()) else if (bytes.size < 65536) byteArrayOf(254.toByte(), (bytes.size shr 8).toByte(), bytes.size.toByte()) else byteArrayOf(255.toByte()) + ByteBuffer.allocate(8).putLong(bytes.size.toLong()).array()
            socket.getOutputStream().write(byteArrayOf(kind.toByte()) + size + mask + ByteArray(bytes.size) { (bytes[it].toInt() xor mask[it and 3].toInt()).toByte() })
        }
    }

    fun hello() = apply { shake.channel.send(1) }
    fun accepted() = apply { assertEquals(2, shake.channel.receive().type) }
    fun ask(kind: Int, body: ByteArray = ByteArray(0)) = shake.channel.send(21, byteArrayOf(kind.toByte()) + body)
    fun reply(): ViewReply {
        val head = ByteBuffer.wrap(shake.channel.receive().body)
        val kind = head.get().toInt(); val index = head.short.toInt(); val revision = head.int; val size = head.long
        val body = ByteArrayOutputStream()
        while (body.size() < size) body.write(shake.channel.receive().body)
        return ViewReply(kind, body.toByteArray(), index, revision)
    }
    override fun close() = socket.close()
}

class ViewServerTest {
    private val open = mutableListOf<Closeable>()
    private fun tablet() = FakeTablet().also { open += it }
    private fun FakeTablet.browser(origin: String = SITE) = FakeBrowser(server.port, origin).also { open += it }
    private fun ViewReply.text() = String(body().readBytes())
    private fun until(what: String, check: () -> Boolean) { repeat(300) { if (check()) return; Thread.sleep(10) }; throw AssertionError("$what never came") }
    private fun get(port: Int, host: String, path: String = "/") = Socket("127.0.0.1", port).use { it.getOutputStream().write("GET $path HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray()); String(it.getInputStream().readBytes()) }
    @AfterTest fun close() = open.forEach { it.close() }

    @Test fun anAllowedBrowserGetsTheNoteItsChangesAndWhatItAsksFor() {
        val tablet = tablet(); val browser = tablet.browser().hello().accepted()
        assertEquals(browser.shake.code, tablet.code)
        assertEquals("First", browser.reply().text())
        tablet.title = "Second"; tablet.server.changed()
        assertEquals("Second", browser.reply().text())
        browser.ask(ViewAsk.PDF)
        assertContentEquals(ByteArray(200_000) { it.toByte() }, browser.reply().body().readBytes())
        browser.close()
        until("the end") { tablet.events.last() == "left" }
    }

    @Test fun aRefusedBrowserGetsNothing() {
        val tablet = tablet().apply { agree = false }; val browser = tablet.browser().hello()
        assertEquals(3, browser.shake.channel.receive().type)
        assertFailsWith<IOException> { browser.shake.channel.receive() }
        assertTrue("watching" !in tablet.events)
    }

    @Test fun onlyTheWebsiteMayCall() {
        val tablet = tablet()
        for (origin in listOf("https://other.example", "null", "http://localhost:4399", "http://127.0.0.1:${tablet.server.port}")) assertTrue("403" in tablet.browser(origin).status, origin)
        assertTrue(tablet.events.isEmpty())
        val developing = FakeTablet(testing = true).also { open += it }
        assertTrue("101" in developing.browser("http://localhost:4399").status)
    }

    @Test fun thePageComesFromTheTabletOnlyWhenAskedForAndByAddress() {
        val tablet = tablet(); val port = tablet.server.port
        assertTrue("404" in get(port, "127.0.0.1:$port"))
        tablet.server.offline = true
        assertTrue("<p>app</p>" in get(port, "127.0.0.1:$port"))
        assertTrue("404" in get(port, "evil.example:$port"))
        assertTrue("404" in get(port, "127.0.0.1:$port", "/other"))
        assertTrue("101" in tablet.browser("http://127.0.0.1:$port").status)
    }

    @Test fun callingUntilTheCodesMatchIsStopped() {
        val tablet = tablet()
        repeat(LinkServer.MAX_UNANSWERED) { tablet.browser().close() }
        assertFailsWith<IOException> { tablet.browser() }
        assertEquals(listOf("blocked"), tablet.events.toList())
    }

    @Test fun nothingIsAnsweredBeforeThePersonAgrees() {
        val tablet = tablet(); val browser = tablet.browser()
        browser.ask(ViewAsk.PDF)
        assertFailsWith<IOException> { browser.shake.channel.receive() }
        assertTrue(tablet.events.isEmpty())
    }

    @Test fun booksArriveWholeOrNotAtAll() {
        val tablet = tablet(); val browser = tablet.browser().hello().accepted(); browser.reply()
        fun send(size: Int, name: String, sent: Int = size) {
            browser.ask(ViewAsk.BOOK, ByteBuffer.allocate(8).putLong(size.toLong()).array() + name.toByteArray())
            // The biggest message there is: with its encryption it needs a frame with a long length.
            for (at in 0 until sent step SecureChannel.MAX_BODY) browser.shake.channel.send(6, ByteArray(minOf(SecureChannel.MAX_BODY, sent - at)) { 7 })
        }
        send(90_000, "a.pdf")
        browser.reply().let { assertEquals(ViewReply.BOOK, it.kind); assertEquals(1, it.index) }
        assertEquals(90_000, tablet.books.single().size)
        assertTrue(!tablet.temporary.exists())
        browser.ask(ViewAsk.ADD, ByteBuffer.allocate(8).putLong(3).array() + "{\"as\":\"notebook\"}".toByteArray()); browser.shake.channel.send(6, "abc".toByteArray())
        assertEquals(2, browser.reply().index); assertEquals("file {\"as\":\"notebook\"} 3", tablet.events.last()); assertEquals("abc", String(tablet.books.last()))
        send(120_000, "big.pdf")
        assertEquals(0, browser.reply().index)
        send(80_000, "cut.pdf", sent = SecureChannel.MAX_BODY); browser.close()
        until("the end") { tablet.events.last() == "left" }
        until("the clean-up") { !tablet.temporary.exists() }
        assertEquals(2, tablet.books.size)
    }

    @Test fun theLastBrowserAllowedIsTheOneThatSees() {
        val tablet = tablet(); val first = tablet.browser().hello().accepted(); first.reply()
        val second = tablet.browser().hello().accepted()
        assertEquals("First", second.reply().text())
        assertFailsWith<IOException> { first.reply() }
        tablet.server.close()
        assertFailsWith<IOException> { second.reply() }
    }

    /** The same numbers are in packages/viewer/test/link.test.ts, so that the two sides can't drift apart. */
    @Test fun keysAreTheOnesTheBrowserMakes() {
        val shared = ByteArray(32) { it.toByte() }; val frames = (1..4).map { n -> ByteArray(n * 10) { n.toByte() } }
        val root = hmac(sha256(*frames.map { sha256(it) }.toTypedArray()), shared, ByteArray(0))
        val digits = (ByteBuffer.wrap(hmac(root, "code".toByteArray())).long ushr 1) % 1_000_000
        assertEquals(VECTOR, "$digits ${hmac(root, "to tablet".toByteArray()).hex()}")
    }

    @Test fun oneAddressCannotTakeEveryPlaceForever() {
        FakeTablet().use { tablet ->
            val idle = List(30) { Socket("127.0.0.1", tablet.server.port) }
            Thread.sleep(300)
            // Those over the limit were hung up on, the others wait for their request.
            val alive = idle.count { it.soTimeout = 100; try { it.getInputStream().read() >= 0 } catch (_: java.net.SocketTimeoutException) { true } catch (_: IOException) { false } }
            idle.forEach { it.close() }
            assertEquals(6, alive)
        }
    }
}

private const val VECTOR = "460247 6d30bd737d9f82391c893f031ff7700d28ec4a0a3fc65b4c9c36e7db420e2b06"
