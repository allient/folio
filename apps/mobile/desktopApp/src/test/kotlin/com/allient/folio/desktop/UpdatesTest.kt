package com.allient.folio.desktop

import com.allient.folio.JArray
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdatesTest {
    private val directory = createTempDirectory("up").toFile()
    private val thread = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(thread.asCoroutineDispatcher())
    private val settings = File(directory, "view.properties")
    @AfterTest fun clean() { scope.cancel(); thread.shutdown(); directory.deleteRecursively() }

    private val bytes = ByteArray(200_000) { it.toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun release(version: String, more: String = "", name: String = "Folio-Desktop-$version-mac-apple-silicon.dmg", digest: String = "sha256:$hash") =
        """{"tag_name":"v$version"$more,"assets":[{"name":"Folio-$version.apk","size":5,"digest":"sha256:$hash"},{"name":"$name","size":${bytes.size},"digest":"$digest","browser_download_url":"https://example.com/evil"}]}"""
    private fun list(vararg releases: String): JArray = readJson("""{"all":[${releases.joinToString(",")}]}""").getArray("all")
    private fun newest(vararg releases: String, current: String = "1.0.58") = Update.newest(list(*releases), current, "mac-apple-silicon.dmg")

    @Test fun onlyANewerPublishedInstallerForThisComputerCounts() {
        assertEquals("1.0.100", newest(release("1.0.59"), release("1.0.100"), release("1.0.60"))?.version, "by number, not by letter")
        assertNull(newest(release("1.0.58"), release("1.0.9")))
        assertEquals("1.0.59", newest(release("1.0.60", name = "Folio-Desktop-1.0.60-windows.msi"), release("1.0.59"))?.version, "a release without an installer for a Mac")
        assertNull(newest(release("1.0.59", ",\"draft\":true"), release("1.0.60", ",\"prerelease\":true"), release("1.0.61", digest = "none"), release("9.9"), """{"tag_name":"v2.0.0"}"""))
        val update = newest(release("1.0.59"))!!
        assertEquals("https://github.com/allient/folio/releases/download/v1.0.59/Folio-Desktop-1.0.59-mac-apple-silicon.dmg", update.address)
        assertEquals("mac-apple-silicon.dmg", Update.installerEnd("Mac OS X", "aarch64")); assertNull(Update.installerEnd("Mac OS X", "x86_64")); assertEquals("windows.msi", Update.installerEnd("Windows 11", "amd64"))
    }

    private inner class Source(var all: () -> JArray = { list(release("1.0.59")) }, var file: ByteArray = bytes) : UpdateSource {
        override fun releases() = all()
        override fun download(update: Update, to: File, onBytes: (Long) -> Unit) { to.writeBytes(file); onBytes(file.size.toLong()) }
    }
    private class Fake(val able: Boolean = true) : Installer {
        var installed = 0; var opened = 0
        override fun prepare(file: File, update: Update) = able
        override fun install() { installed++ }
        override fun byHand(file: File) { opened++ }
    }
    private fun updates(source: UpdateSource, installer: Installer = Fake(), current: String? = "1.0.58") = Updates(ViewSettings(settings), File(directory, "update"), scope, source, current, installer, "mac-apple-silicon.dmg")
    private fun until(what: String, done: () -> Boolean) { val end = System.nanoTime() + 5_000_000_000; while (!done()) { assertTrue(System.nanoTime() < end, what); Thread.sleep(5) } }
    private fun on(work: () -> Unit) = runBlocking { scope.launch { work() }.join() }

    @Test fun aNewVersionIsFoundQuietlyDownloadedAndInstalled() {
        val fake = Fake(); val updates = updates(Source(), fake); var left = 0
        scope.launch { updates.watch() }
        until("found") { updates.step == UpdateStep.Available }
        assertFalse(updates.open); assertEquals("1.0.59", updates.update?.version)
        on { updates.install { left++ } }; assertEquals(0, left, "nothing is here yet")
        on(updates::download); until("ready") { updates.step == UpdateStep.Ready }
        on { updates.install { left++ } }
        assertEquals(1, left); assertEquals(1, fake.installed)
        // The same version as before the next time: it did not take, so the person does it.
        val again = updates(Source(), fake)
        on(again::show); until("found again") { again.step == UpdateStep.Available }
        on(again::download); until("by hand") { again.step == UpdateStep.ByHand }
        on(again::byHand); until("opened") { fake.opened == 1 }
        // And when it did take, nothing is left to say.
        val after = updates(Source(), fake, "1.0.59")
        on(after::show); until("newest") { after.step == UpdateStep.Newest }; assertNull(after.update)
    }

    @Test fun aFileThatIsNotTheOnePublishedIsRefused() {
        for (wrong in listOf(bytes.copyOf().also { it[7] = 0 }, bytes.copyOf(100))) {
            val updates = updates(Source(file = wrong))
            on(updates::show); until("found") { updates.step == UpdateStep.Available }
            on(updates::download); until("refused") { updates.step == UpdateStep.DownloadFailed }
            assertEquals(emptyList(), File(directory, "update").list()!!.toList())
        }
    }

    @Test fun withoutInternetOnlyWhoAsksIsTold() {
        var asked = 0
        val source = Source({ asked++; throw IOException("offline") })
        val updates = updates(source)
        scope.launch { updates.watch() }; until("looked") { asked == 1 }; Thread.sleep(50)
        assertEquals(UpdateStep.Idle, updates.step)
        on(updates::show); until("told") { updates.step == UpdateStep.CheckFailed }
        on { updates.automatic = false }
        val later = updates(source); assertFalse(later.automatic)
        scope.launch { later.watch() }; Thread.sleep(100); assertEquals(2, asked, "turned off")
        scope.launch { updates(source, current = null).watch() }; Thread.sleep(50); assertEquals(2, asked, "not installed")
    }

    /** The real thing with a tiny app: a disk image is unpacked and the new app takes the old one's place once the process is gone. */
    @Test fun onAMacTheAppIsReplacedAndOpened() {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        fun app(at: File, version: String, id: String = "com.allient.folio.test") = at.apply {
            File(this, "Contents/MacOS").mkdirs()
            File(this, "Contents/MacOS/Tiny").run { writeText("#!/bin/sh\necho $version > \"${directory.path}/opened\"\n"); setExecutable(true) }
            File(this, "Contents/Info.plist").writeText("""<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict><key>CFBundleIdentifier</key><string>$id</string><key>CFBundleExecutable</key><string>Tiny</string><key>CFBundlePackageType</key><string>APPL</string><key>LSUIElement</key><true/><key>CFBundleShortVersionString</key><string>$version</string></dict></plist>""")
            assertEquals(0, ProcessBuilder("/usr/bin/codesign", "-s", "-", path).redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor())
        }
        fun image(name: String, version: String, id: String = "com.allient.folio.test"): File {
            val folder = File(directory, name).apply { mkdirs() }; app(File(folder, "Tiny.app"), version, id)
            return File(directory, "$name.dmg").also { assertEquals(0, ProcessBuilder("/usr/bin/hdiutil", "create", "-srcfolder", folder.path, "-format", "UDZO", it.path).redirectErrorStream(true).start().also { made -> made.inputStream.readBytes() }.waitFor()) }
        }
        val home = File(directory, "My Apps").apply { mkdirs() }; val here = app(File(home, "Tiny.app"), "1.0.58")
        val running = ProcessBuilder("/bin/sleep", "60").start()
        val installer = MacInstaller(here, running.pid()); val update = Update("1.0.59", "x.dmg", 1, hash)
        assertFalse(installer.prepare(image("other", "1.0.59", "com.example.other"), update), "another app")
        assertFalse(installer.prepare(image("old", "1.0.57"), update), "another version")
        assertTrue(installer.prepare(image("new", "1.0.59"), update))
        installer.install(); Thread.sleep(400)
        assertTrue("1.0.58" in File(here, "Contents/Info.plist").readText(), "not while it runs")
        running.destroy()
        val opened = File(directory, "opened")
        until("the new one opened") { opened.exists() && opened.readText().trim() == "1.0.59" }
        assertTrue("1.0.59" in File(here, "Contents/Info.plist").readText()); assertEquals(listOf("Tiny.app"), home.list()!!.toList())
        assertFalse(MacInstaller(File("/Volumes/Folio/Folio.app")).prepare(opened, update), "opened from the image")
    }
}
