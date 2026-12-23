package com.allient.folio.link

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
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
    private val notes = Random(7).nextBytes(300_000)
    private val target = File(directory, "got")
    private val opened = mutableListOf<AutoCloseable>()
    @AfterTest fun clean() { opened.forEach { it.close() }; directory.deleteRecursively() }

    private inner class Tablet(val answer: (String) -> Boolean = { true }) : TabletSide {
        val devices = mutableListOf<PairedDevice>()
        var asked: Pair<String, String>? = null
        var packed = 0
        var error: Exception? = null
        val finished = CountDownLatch(1)
        override val name = "Tablet"
        override fun paired() = devices.toList()
        override fun remember(device: PairedDevice) { devices += device }
        override fun approve(name: String, code: String, gone: () -> Boolean): Boolean { asked = name to code; questions++; return if (patient) { while (!gone()) Thread.sleep(10); false } else answer(code) }
        var questions = 0; @Volatile var patient = false; @Volatile var stopped = false
        override fun blocked() { stopped = true }
        override fun library() = File(directory, "packed${packed++}").apply { writeBytes(notes) }
        override fun sending(name: String, fraction: Float) = Unit
        override fun sent(name: String) = finished.countDown()
        override fun failed(error: Exception) { this.error = error; finished.countDown() }
        val server = LinkServer(this).also { it.start(); opened += it }
    }

    private class Computer { val devices = mutableListOf<PairedDevice>(); var code: String? = null; var last = 0f }
    private fun Computer.get(port: Int): String = LinkCall().use { call ->
        code = null
        call.library("127.0.0.1", port, "Mac", devices, target, { _, code -> this.code = code }, { devices += it }, { last = it })
    }

    @Test fun firstTimeBothShowTheSameCodeAndLaterNone() {
        val tablet = Tablet(); val computer = Computer()
        assertEquals("Tablet", computer.get(tablet.server.port))
        assertContentEquals(notes, target.readBytes()); assertEquals(1f, computer.last)
        assertTrue(Regex("\\d{6}").matches(computer.code!!)); assertEquals<Any?>("Mac" to computer.code, tablet.asked)
        assertTrue(tablet.finished.await(5, TimeUnit.SECONDS)); assertFalse(File(directory, "packed0").exists())
        tablet.asked = null; target.delete()
        computer.get(tablet.server.port)
        assertContentEquals(notes, target.readBytes()); assertNull(computer.code); assertNull(tablet.asked)
        // Forgotten on the tablet: asks again.
        tablet.devices.clear()
        computer.get(tablet.server.port)
        assertEquals(computer.code, tablet.asked?.second)
    }

    @Test fun refusingSendsNothingAndPairsNobody() {
        val tablet = Tablet { false }; val computer = Computer()
        assertFailsWith<LinkRefusedException> { computer.get(tablet.server.port) }
        assertFalse(target.exists()); assertEquals(0, tablet.packed)
        assertTrue(tablet.devices.isEmpty() && computer.devices.isEmpty())
    }

    @Test fun anIdWithoutItsSecretGetsNothing() {
        val tablet = Tablet(); val computer = Computer()
        computer.get(tablet.server.port); target.delete()
        val thief = Computer().apply { devices += PairedDevice(computer.devices.single().id, "x", ByteArray(32)) }
        assertFailsWith<IOException> { thief.get(tablet.server.port) }
        assertFalse(target.exists()); assertEquals(1, tablet.packed)
        // And a false tablet that says it knows the computer.
        val impostor = Tablet().apply { devices += thief.devices }
        assertFailsWith<IOException> { computer.get(impostor.server.port) }
        assertEquals(0, impostor.packed)
    }

    @Test fun somebodyInTheMiddleMakesTheCodesDiffer() {
        val tablet = Tablet { false }
        val middle = ServerSocket(0).also { opened += it }
        val computer = Computer()
        val relay = thread {
            middle.accept().use { fromComputer ->
                // Plays the tablet to the computer and the computer to the tablet.
                val one = Handshake.asTablet(fromComputer, "Tablet", emptyList())
                Socket("127.0.0.1", tablet.server.port).use { toTablet ->
                    val two = Handshake.asComputer(toTablet, "Mac", emptyList())
                    two.channel.send(1); runCatching { two.channel.receive() }
                    assertTrue(one.code != two.code)
                }
            }
        }
        assertFailsWith<IOException> { computer.get(middle.localPort) }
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
        assertEquals("The key is not the one promised", assertFailsWith<IOException> { Computer().get(server.localPort) }.message)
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
            Socket("127.0.0.1", tablet.server.port).use { it.getOutputStream().write(bytes) }
        assertEquals("Tablet", Computer().get(tablet.server.port)); assertNull(tablet.error)
    }

    @Test fun closingTheTabletsScreenEndsTheCall() {
        val waiting = CountDownLatch(1); val release = CountDownLatch(1)
        val tablet = Tablet { waiting.countDown(); release.await(5, TimeUnit.SECONDS); true }
        thread { waiting.await(5, TimeUnit.SECONDS); tablet.server.close(); release.countDown() }
        assertFailsWith<IOException> { Computer().get(tablet.server.port) }
        assertEquals(0, tablet.packed); assertTrue(tablet.devices.isEmpty())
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
        computer.get(tablet.server.port); target.delete()
        repeat(LinkServer.MAX_UNANSWERED + 2) { runCatching { Socket("127.0.0.1", tablet.server.port).use { Handshake.asComputer(it, "x", emptyList()) } } }
        computer.get(tablet.server.port)
        assertContentEquals(notes, target.readBytes())
    }

    @Test fun cancellingOnTheComputerWithdrawsTheQuestion() {
        val tablet = Tablet().apply { patient = true }; val computer = Computer()
        val call = LinkCall(); val shown = CountDownLatch(1)
        val first = thread { runCatching { call.library("127.0.0.1", tablet.server.port, "Mac", emptyList(), target, { _, _ -> shown.countDown() }, {}, {}) } }
        assertTrue(shown.await(5, TimeUnit.SECONDS)); Thread.sleep(100); call.close(); first.join(5000)
        tablet.patient = false
        val start = System.nanoTime()
        computer.get(tablet.server.port)
        assertTrue(System.nanoTime() - start < 3_000_000_000); assertEquals(1, tablet.devices.size); assertNull(tablet.error)
    }

    @Test fun namesAreOneShortLine() {
        assertEquals("Mac Book", Handshake.label(" Mac\n Book\u202E"))
        assertEquals("?", Handshake.label("\u0000")); assertEquals(30, Handshake.label("x".repeat(99)).length)
    }
}
