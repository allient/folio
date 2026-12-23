package com.allient.folio

import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.link.LinkCall
import com.allient.folio.link.LinkRefusedException
import com.allient.folio.link.PairedDevice
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** **Show on a computer** on the device itself, called by the computer's own code. */
@RunWith(AndroidJUnit4::class)
class ComputerLinkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val main = Handler(Looper.getMainLooper())
    private val target = File(context.cacheDir, "link-test.folio")
    private val before = PairedComputers(context).all().map { it.id }
    private val packed = ByteArray(200_000) { (it * 31).toByte() }
    private val link = ComputerLink(context, { main.post(it) }) { File(context.cacheDir, "link-packed").apply { writeBytes(packed) } }
    private val worker = Executors.newSingleThreadExecutor()

    @After fun clean() {
        onMain { link.stop() }; worker.shutdownNow(); target.delete()
        PairedComputers(context).run { all().filter { it.id !in before }.forEach { forget(it.id) } }
    }

    private fun onMain(work: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(work)
    private fun waitFor(what: String, check: () -> Boolean) {
        repeat(100) { var done = false; onMain { done = check() }; if (done) return; Thread.sleep(100) }
        throw AssertionError("$what never came; the state is ${link.state}")
    }
    private fun call(port: Int, paired: List<PairedDevice>, codes: MutableList<String>, pairings: MutableList<PairedDevice>) = worker.submit(Callable {
        LinkCall().use { it.library("127.0.0.1", port, "Test computer", paired, target, { _, code -> codes += code }, { device -> pairings += device }, {}) }
    })
    private fun port() = link.address!!.substringAfterLast(':').toInt()

    @Test fun aComputerIsAskedAboutOnceAndGetsTheNotes() {
        onMain { link.start() }
        val codes = mutableListOf<String>(); val pairings = mutableListOf<PairedDevice>()
        val first = call(port(), emptyList(), codes, pairings)
        waitFor("the question") { link.state is LinkState.Asking }
        assertEquals(codes.single(), (link.state as LinkState.Asking).code)
        onMain { link.answer(link.state as LinkState.Asking, true) }
        assertEquals(link.name.take(30), first.get(20, TimeUnit.SECONDS))
        assertArrayEquals(packed, target.readBytes())
        waitFor("the end") { link.state == LinkState.Sent("Test computer") && link.computers.any { it.id == pairings.single().id } }
        assertFalse(File(context.cacheDir, "link-packed").exists())
        call(port(), pairings.toList(), codes, pairings).get(20, TimeUnit.SECONDS)
        assertEquals("the second time shows no code", 1, codes.size)
    }

    @Test fun refusingAndLeavingSendNothing() {
        onMain { link.start() }
        val codes = mutableListOf<String>(); val pairings = mutableListOf<PairedDevice>()
        val refused = call(port(), emptyList(), codes, pairings)
        waitFor("the question") { link.state is LinkState.Asking }
        onMain { link.answer(link.state as LinkState.Asking, false) }
        assertTrue(runCatching { refused.get(20, TimeUnit.SECONDS) }.exceptionOrNull()?.cause is LinkRefusedException)
        val left = call(port(), emptyList(), codes, pairings)
        waitFor("the question") { link.state is LinkState.Asking }
        val port = port()
        onMain { link.stop() }
        assertTrue(runCatching { left.get(20, TimeUnit.SECONDS) }.isFailure)
        assertTrue("nothing answers once the screen is closed", runCatching { java.net.Socket("127.0.0.1", port).close() }.isFailure)
        assertTrue(pairings.isEmpty()); assertFalse(target.exists() && target.length() > 0)
        assertNull(PairedComputers(context).all().firstOrNull { it.id !in before })
    }
}
