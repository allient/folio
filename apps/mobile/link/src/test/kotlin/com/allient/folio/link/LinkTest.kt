package com.allient.folio.link

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkTest {
    private val directory = createTempDirectory("folio-link-test").toFile()
    private val opened = mutableListOf<AutoCloseable>()
    @AfterTest fun clean() { opened.forEach { it.close() }; directory.deleteRecursively() }

    private inner class Tablet(silence: Int = 60_000, val answer: (String) -> Boolean = { true }) : TabletSide {
        val devices = mutableListOf<PairedDevice>()
        var asked: Pair<String, String>? = null
        @Volatile var questions = 0; @Volatile var patient = false; @Volatile var stopped = false
        val here: MutableList<String> = Collections.synchronizedList(mutableListOf())
        /** What the computer was not told yet. */
        val news = LinkedBlockingQueue<String>()
        val pages = ConcurrentHashMap(mapOf("a" to notes))
        val books = ConcurrentHashMap<String, ByteArray>()
        override val name = "Tablet"
        /** Runs right after the greeting has read the pairings. */
        @Volatile var greeted: (() -> Unit)? = null
        override fun paired() = devices.toList().also { greeted?.let { greeted = null; it() } }
        override fun remember(device: PairedDevice) { devices += device }
        override fun approve(name: String, code: String, gone: () -> Boolean): Boolean { asked = name to code; questions++; return if (patient) { while (!gone()) Thread.sleep(10); false } else answer(code) }
        override fun blocked() { stopped = true }
        override fun connected(computer: PairedDevice) { here += "+${computer.name}"; news += "hello" }
        override fun left(computer: PairedDevice) { here += "-${computer.name}" }
        override fun news() = news.poll()?.let { ViewReply(1, it.toByteArray()) }
        /** Holds an answer back. */
        @Volatile var slow: CountDownLatch? = null
        override fun answer(ask: Int, body: ByteArray): ViewReply { slow?.await(5, TimeUnit.SECONDS); return page(body) }
        private fun page(body: ByteArray) = pages[String(body)]?.let { ViewReply(LinkReply.PAGE, it) } ?: ViewReply(LinkReply.NONE)
        override fun expectFile(about: String, size: Long) = about.let { name -> if (name.endsWith(".pdf")) File(directory, "arriving-$name/$name").apply { parentFile.mkdirs() } else null }
        override fun takeFile(about: String, file: File): Int { books[about] = file.readBytes(); return if (about.startsWith("whole")) 2 else 1 }
        val server = LinkServer(this, 0, silence).also { it.start(); opened += it }
        fun tell(text: String) { news += text; server.changed() }
    }

    private inner class Computer(val silence: Int = 60_000, val same: Future<Boolean> = CompletableFuture.completedFuture(true)) { val devices = mutableListOf<PairedDevice>(); var code: String? = null; var tablet = ""
        fun call(port: Int): LinkCall = LinkCall(silence).also { call ->
            opened += call; code = null
            tablet = call.connect("127.0.0.1", port, "Mac", devices, { _, code -> this.code = code; same }, { devices += it })
        }
        /** One call that gets the page "a". */
        fun get(port: Int): ByteArray = call(port).use { it.expect("hello"); it.ask(LinkAsk.PAGE, "a"); it.reply().bytes(1_000_000) }
    }
    private fun LinkCall.reply(): LinkBlob { while (true) next()?.let { return it } }
    private fun LinkCall.expect(text: String) = assertEquals(text, String(reply().bytes(100)))
    private fun waitFor(what: String, check: () -> Boolean) { repeat(500) { if (check()) return; Thread.sleep(10) }; throw AssertionError(what) }
    private val notes = Random(7).nextBytes(300_000)

    @Test fun firstTimeBothShowTheSameCodeAndLaterNone() {
        val tablet = Tablet(); val computer = Computer()
        assertContentEquals(notes, computer.get(tablet.server.port)); assertEquals("Tablet", computer.tablet)
        assertTrue(Regex("\\d{6}").matches(computer.code!!)); assertEquals<Any?>("Mac" to computer.code, tablet.asked)
        tablet.asked = null
        assertContentEquals(notes, computer.get(tablet.server.port)); assertNull(computer.code); assertNull(tablet.asked)
        // Forgotten on the tablet: asks again.
        tablet.devices.clear()
        computer.get(tablet.server.port)
        assertEquals(computer.code, tablet.asked?.second)
    }

    @Test fun refusingSendsNothingAndPairsNobody() {
        val tablet = Tablet { false }; val computer = Computer()
        assertFailsWith<LinkRefusedException> { computer.call(tablet.server.port) }
        assertTrue(tablet.here.isEmpty() && tablet.devices.isEmpty() && computer.devices.isEmpty())
    }

    @Test fun nothingHappensBeforeAYesOnTheComputerEither() {
        val tablet = Tablet(); val answer = CompletableFuture<Boolean>(); val computer = Computer(same = answer)
        val result = CompletableFuture<Throwable?>()
        val waiting = thread { result.complete(runCatching { computer.call(tablet.server.port) }.exceptionOrNull()) }
        waitFor("the tablet said yes") { tablet.questions == 1 }; Thread.sleep(300)
        assertTrue(tablet.here.isEmpty() && tablet.devices.isEmpty() && computer.devices.isEmpty() && !result.isDone)
        answer.complete(false); waiting.join(5000)
        assertTrue(result.getNow(null) is IOException)
        Thread.sleep(200); assertTrue(tablet.here.isEmpty() && tablet.devices.isEmpty() && computer.devices.isEmpty())
        Computer().get(tablet.server.port)
    }

    @Test fun forgettingCutsOffTheComputerWhateverItsNameIsNow() {
        val tablet = Tablet(); val computer = Computer(); val other = Computer()
        other.get(tablet.server.port)
        val call = computer.call(tablet.server.port); call.expect("hello")
        tablet.server.forget(other.devices.single().id); tablet.tell("still"); call.expect("still")
        val id = computer.devices.single().id
        tablet.devices.removeAll { it.id == id }; tablet.server.forget(id)
        assertFailsWith<IOException> { while (true) call.next() }
    }

    @Test fun newsComeWhenTheyHappenAndAnswersInTheOrderOfTheQuestions() {
        val tablet = Tablet(); val call = Computer().call(tablet.server.port)
        call.expect("hello")
        tablet.tell("one"); call.expect("one")
        tablet.pages["b"] = byteArrayOf(5); tablet.pages["empty"] = ByteArray(0)
        for (page in listOf("a", "b", "missing", "empty")) call.ask(LinkAsk.PAGE, page)
        assertContentEquals(notes, call.reply().bytes(1_000_000)); assertContentEquals(byteArrayOf(5), call.reply().bytes(9))
        assertEquals(LinkReply.NONE, call.reply().kind)
        // Not read: the next one still comes whole.
        call.ask(LinkAsk.PAGE, "a"); assertEquals(0, call.reply().size); assertEquals(notes.size.toLong(), call.reply().size)
        tablet.tell("two"); call.expect("two")
        call.ask(LinkAsk.PAGE, "a"); assertFailsWith<IOException> { call.reply().bytes(1000) }
    }

    @Test fun aBookArrivesWhileNewsGoOn() {
        val tablet = Tablet(); val call = Computer().call(tablet.server.port); call.expect("hello")
        val book = Random(1).nextBytes(5_000_000); var last = 0f
        val sending = thread { call.sendFile("b.pdf", book.size.toLong(), book.inputStream()) { last = it } }
        tablet.tell("meanwhile"); call.ask(LinkAsk.PAGE, "a")
        val kinds = List(3) { call.reply().kind }
        sending.join(5000)
        assertEquals(setOf(1, LinkReply.PAGE, LinkReply.ADDED), kinds.toSet()); assertEquals(1f, last)
        assertContentEquals(book, tablet.books["b.pdf"])
        call.sendFile("photo.png", 3, byteArrayOf(1, 2, 3).inputStream()) { }
        call.reply().let { assertEquals(LinkReply.ADDED to 0, it.kind to it.index) }
        call.sendFile("whole.pdf", 3, byteArrayOf(1, 2, 3).inputStream()) { }
        call.reply().let { assertEquals(LinkReply.ADDED to 2, it.kind to it.index) }; tablet.books.remove("whole.pdf")
        // Half a book leaves nothing behind.
        assertFailsWith<IOException> { call.sendFile("half.pdf", 100_000, ByteArray(70_000).inputStream()) { } }
        waitFor("the end") { "-Mac" in tablet.here }
        assertTrue(directory.list()!!.none { it.startsWith("arriving-") }); assertEquals(1, tablet.books.size)
    }

    @Test fun writingALotDuringOneSlowAnswerKeepsTheCall() {
        val tablet = Tablet(); val call = Computer().call(tablet.server.port); call.expect("hello")
        val slow = CountDownLatch(1); tablet.slow = slow
        call.ask(LinkAsk.PAGE, "a"); Thread.sleep(200)
        repeat(500) { tablet.server.changed() }
        call.ask(LinkAsk.PAGE, "a"); Thread.sleep(200)
        tablet.news += "all of it"; tablet.server.changed(); slow.countDown()
        val kinds = List(3) { call.reply().let { it.kind to it.size } }
        assertEquals(setOf(LinkReply.PAGE to notes.size.toLong(), 1 to 9L), kinds.toSet())
    }

    @Test fun aComputerThatAsksForTooMuchAtOnceIsLetGo() {
        val tablet = Tablet(); val call = Computer().call(tablet.server.port); call.expect("hello")
        tablet.slow = CountDownLatch(1).also { slow -> opened += AutoCloseable { slow.countDown() } }
        assertFailsWith<IOException> { repeat(500) { call.ask(LinkAsk.PAGE, "a") }; while (true) call.next() }
    }

    /** A network that carries [speed] bytes a second from the tablet, or to it. */
    private fun slowly(port: Int, speed: Int): Int {
        val between = ServerSocket(0).also { it.receiveBufferSize = 32 * 1024; opened += it }
        thread(isDaemon = true) {
            val near = between.accept(); val far = Socket().also { it.receiveBufferSize = 32 * 1024; it.connect(java.net.InetSocketAddress("127.0.0.1", port)) }
            opened += near; opened += far
            fun pass(from: Socket, to: Socket) = thread(isDaemon = true) { runCatching {
                val buffer = ByteArray(16 * 1024)
                while (true) { val read = from.getInputStream().read(buffer); if (read < 0) break; to.getOutputStream().write(buffer, 0, read); if (read > 1000) Thread.sleep(read * 1000L / speed) }
            }; near.close(); far.close() }
            pass(near, far); pass(far, near)
        }
        return between.localPort
    }

    @Test fun oneThingThatTakesLongerThanTheSilenceAllowedStillArrives() {
        val tablet = Tablet(silence = 1000); val big = Random(2).nextBytes(12_000_000); tablet.pages["big"] = big
        val call = Computer(silence = 1000).call(slowly(tablet.server.port, 3_000_000)); call.expect("hello")
        val start = System.nanoTime()
        call.ask(LinkAsk.PAGE, "big"); assertContentEquals(big, call.reply().bytes(20_000_000))
        assertTrue(System.nanoTime() - start > 2_000_000_000)
        call.sendFile("big.pdf", big.size.toLong(), big.inputStream()) { }
        call.reply().let { assertEquals(LinkReply.ADDED to 1, it.kind to it.index) }
        tablet.tell("still"); call.expect("still")
    }

    @Test fun aComputerThatSaysNothingAnymoreIsLetGo() {
        val tablet = Tablet(silence = 600)
        Socket("127.0.0.1", tablet.server.port).use { socket ->
            val shake = Handshake.asComputer(socket, "Mac", emptyList())
            shake.channel.send(HELLO); assertEquals(ACCEPTED, shake.channel.receive().type); shake.channel.send(START)
            waitFor("the end") { "-Mac" in tablet.here }
        }
    }

    @Test fun aComputerForgottenWhileItCallsIsNotLetIn() {
        val tablet = Tablet(); val computer = Computer()
        computer.get(tablet.server.port); waitFor("it left") { "-Mac" in tablet.here }
        tablet.greeted = { tablet.devices.clear() }
        assertFailsWith<IOException> { computer.call(tablet.server.port).use { it.expect("hello") } }
        assertEquals(1, tablet.here.count { it == "+Mac" })
    }

    @Test fun theComputerAllowedLastIsTheOneServed() {
        val tablet = Tablet(); val computer = Computer()
        val first = computer.call(tablet.server.port); first.expect("hello")
        val second = computer.call(tablet.server.port); second.expect("hello")
        assertFailsWith<IOException> { while (true) first.next() }
        assertEquals(listOf("+Mac", "-Mac", "+Mac"), tablet.here.toList())
        tablet.tell("still"); second.expect("still")
    }

    @Test fun aTabletThatStopsEndsTheCallAndAComputerThatLeavesIsNoticed() {
        val tablet = Tablet(); val computer = Computer()
        computer.call(tablet.server.port).use { it.expect("hello") }
        waitFor("the computer left") { tablet.here.toList() == listOf("+Mac", "-Mac") }
        val call = computer.call(tablet.server.port); call.expect("hello")
        tablet.server.close()
        assertFailsWith<IOException> { while (true) call.next() }
    }

    @Test fun anIdWithoutItsSecretGetsNothing() {
        val tablet = Tablet(); val computer = Computer()
        computer.get(tablet.server.port)
        val thief = Computer().apply { devices += PairedDevice(computer.devices.single().id, "x", ByteArray(32)) }
        assertFailsWith<IOException> { thief.call(tablet.server.port) }
        assertEquals(1, tablet.here.count { it == "+Mac" })
        // And a false tablet that says it knows the computer.
        val impostor = Tablet().apply { devices += thief.devices }
        assertFailsWith<IOException> { computer.call(impostor.server.port) }
        assertTrue(impostor.here.isEmpty())
    }

    @Test fun somebodyInTheMiddleMakesTheCodesDiffer() {
        val tablet = Tablet { false }
        val middle = ServerSocket(0).also { opened += it }
        val computer = Computer()
        val relay = thread {
            middle.accept().use { fromComputer ->
                // Plays the tablet to the computer and the computer to the tablet.
                val one = Handshake.asTablet(fromComputer.getInputStream(), fromComputer.getOutputStream(), "Tablet", emptyList())
                Socket("127.0.0.1", tablet.server.port).use { toTablet ->
                    val two = Handshake.asComputer(toTablet, "Mac", emptyList())
                    two.channel.send(1); runCatching { two.channel.receive() }
                    assertTrue(one.code != two.code)
                }
            }
        }
        assertFailsWith<IOException> { computer.call(middle.localPort) }
        relay.join(5000)
        assertTrue(computer.code != tablet.asked!!.second)
    }

    @Test fun aKeyChangedAfterItsPromiseIsRefused() {
        val server = ServerSocket(0).also { opened += it }
        thread { server.accept().use { socket ->
            val input = DataInputStream(socket.getInputStream()); val output = DataOutputStream(socket.getOutputStream())
            fun read() = ByteArray(input.readUnsignedShort()).also(input::readFully)
            fun write(bytes: ByteArray) { output.writeShort(bytes.size); output.write(bytes); output.flush() }
            read(); write(byteArrayOf(-1) + ByteArray(32) + "T".toByteArray()); read(); write(Curve.encode(Curve.pair()) + ByteArray(16)); Thread.sleep(300)
        } }
        assertEquals("The key is not the one promised", assertFailsWith<IOException> { Computer().call(server.localPort) }.message)
    }

    @Test fun badPointsAreRefused() {
        assertFailsWith<IOException> { Curve.agree(Curve.pair(), ByteArray(64)) }
        val good = Curve.encode(Curve.pair())
        assertFailsWith<IOException> { Curve.agree(Curve.pair(), good.also { it[63] = (it[63] + 1).toByte() }) }
        repeat(50) { val a = Curve.pair(); val b = Curve.pair(); assertContentEquals(Curve.agree(a, Curve.encode(b)), Curve.agree(b, Curve.encode(a))) }
    }

    @Test fun nonsenseDoesNotStopTheTabletAnswering() {
        val tablet = Tablet()
        for (bytes in listOf(ByteArray(0), "GET / HTTP/1.1\r\n\r\n".toByteArray(), byteArrayOf(0, 5, 1, 2, 3, 4, 5), ByteArray(3000) { -1 }))
            connected(tablet.server.port).use { it.getOutputStream().write(bytes) }
        Thread.sleep(500) // Windows refuses a caller while the queue is full.
        assertContentEquals(notes, Computer().get(tablet.server.port))
    }

    @Test fun closingTheTabletsScreenEndsTheCall() {
        val waiting = CountDownLatch(1); val release = CountDownLatch(1)
        val tablet = Tablet { waiting.countDown(); release.await(5, TimeUnit.SECONDS); true }
        thread { waiting.await(5, TimeUnit.SECONDS); tablet.server.close(); release.countDown() }
        assertFailsWith<IOException> { Computer().get(tablet.server.port) }
        assertTrue(tablet.here.isEmpty() && tablet.devices.isEmpty())
    }

    @Test fun callingUntilTheCodesMatchIsStopped() {
        val tablet = Tablet()
        fun peek() = Socket("127.0.0.1", tablet.server.port).use { Handshake.asComputer(it.apply { soTimeout = 5000 }, "Mac", emptyList()).code }
        // A caller that sees the code and hangs up, so that nothing shows on the tablet.
        repeat(LinkServer.MAX_UNANSWERED) { peek() }
        assertFailsWith<IOException> { peek() }
        assertTrue(tablet.stopped); assertEquals(0, tablet.questions)
        assertFailsWith<IOException> { Computer().get(tablet.server.port) }
    }

    @Test fun aPairedComputerIsAnsweredWhateverStrangersDo() {
        val tablet = Tablet(); val computer = Computer()
        computer.get(tablet.server.port)
        repeat(LinkServer.MAX_UNANSWERED + 2) { runCatching { Socket("127.0.0.1", tablet.server.port).use { Handshake.asComputer(it, "x", emptyList()) } } }
        assertContentEquals(notes, computer.get(tablet.server.port))
    }

    @Test fun cancellingOnTheComputerWithdrawsTheQuestion() {
        val tablet = Tablet().apply { patient = true }; val computer = Computer()
        val call = LinkCall(); val shown = CountDownLatch(1)
        val first = thread { runCatching { call.connect("127.0.0.1", tablet.server.port, "Mac", emptyList(), { _, _ -> shown.countDown(); CompletableFuture<Boolean>() }, {}) } }
        assertTrue(shown.await(5, TimeUnit.SECONDS)); Thread.sleep(100); call.close(); first.join(5000)
        tablet.patient = false
        val start = System.nanoTime()
        computer.get(tablet.server.port)
        assertTrue(System.nanoTime() - start < 3_000_000_000); assertEquals(1, tablet.devices.size)
    }

    @Test fun namesAreOneShortLine() {
        assertEquals("Mac Book", Handshake.label(" Mac\n Book\u202E"))
        assertEquals("?", Handshake.label("\u0000")); assertEquals(30, Handshake.label("x".repeat(99)).length)
    }
}

/** A connection to a server that may be busy: with its queue full, Windows refuses where other systems (and a tablet) let the caller wait. */
internal fun connected(port: Int): Socket {
    repeat(50) { try { return Socket("127.0.0.1", port) } catch (_: java.net.ConnectException) { Thread.sleep(100) } }
    return Socket("127.0.0.1", port)
}
