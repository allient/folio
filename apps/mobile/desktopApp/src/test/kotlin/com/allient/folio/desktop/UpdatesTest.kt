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
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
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
        assertEquals("1.0.59", newest(release("1.0.60", name = "Folio-Desktop-1.0.60-windows.exe"), release("1.0.59"))?.version, "a release without an installer for a Mac")
        assertNull(newest(release("1.0.59", ",\"draft\":true"), release("1.0.60", ",\"prerelease\":true"), release("1.0.61", digest = "none"), release("9.9"), """{"tag_name":"v2.0.0"}"""))
        val update = newest(release("1.0.59"))!!
        assertEquals("https://github.com/allient/folio/releases/download/v1.0.59/Folio-Desktop-1.0.59-mac-apple-silicon.dmg", update.address)
        assertEquals("mac-apple-silicon.dmg", Update.installerEnd("Mac OS X", "aarch64")); assertEquals("mac-intel.dmg", Update.installerEnd("Mac OS X", "x86_64")); assertNull(Update.installerEnd("Linux", "amd64")); assertEquals("windows.exe", Update.installerEnd("Windows 11", "amd64"))
    }

    private inner class Source(var all: () -> JArray = { list(release("1.0.59")) }, var file: ByteArray = bytes) : UpdateSource {
        override fun releases(page: Int) = all()
        override fun download(update: Update, to: File, onBytes: (Long) -> Unit) { to.writeBytes(file); onBytes(file.size.toLong()) }
    }
    private class Fake(val answer: Prepared = Prepared.Ready) : Installer {
        var installed = 0; var opened = 0
        override fun prepare(file: File, update: Update, byHand: Boolean) = if (byHand) Prepared.ByHand else answer
        override fun install() { installed++ }
        override fun byHand(file: File) { opened++ }
    }
    private fun updates(source: UpdateSource, installer: Installer = Fake(), current: String? = "1.0.58") = Updates(ViewSettings(settings), File(directory, "update"), scope, source, current, installer, "mac-apple-silicon.dmg")
    private fun until(what: String, done: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000; while (!done()) { assertTrue(System.nanoTime() < end, what); Thread.sleep(5) } }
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
            on(updates::download); until("refused") { updates.step == UpdateStep.Refused }
            assertEquals(emptyList(), File(directory, "update").list()!!.toList())
        }
        // The right file with another app in it is not offered to be installed by hand either.
        val fake = Fake(Prepared.Refused); val updates = updates(Source(), fake)
        on(updates::show); until("found") { updates.step == UpdateStep.Available }
        on(updates::download); until("refused") { updates.step == UpdateStep.Refused }
        on(updates::byHand); on { updates.install { error("left") } }; Thread.sleep(50)
        assertEquals(0, fake.opened + fake.installed); assertEquals(emptyList(), File(directory, "update").list()!!.toList())
    }

    @Test fun aStalledDownloadCanBeCancelledAndStartedAgain() {
        val stalled = CountDownLatch(1); val ended = CountDownLatch(1); var times = 0
        val source = object : UpdateSource {
            override fun releases(page: Int) = list(release("1.0.59"))
            override fun download(update: Update, to: File, onBytes: (Long) -> Unit) {
                to.writeBytes(bytes)
                if (times++ == 0) try { stalled.await(); onBytes(bytes.size.toLong()) } finally { ended.countDown() }
            }
        }
        val updates = updates(source)
        on(updates::show); until("found") { updates.step == UpdateStep.Available }
        on(updates::download); until("stalled") { times == 1 }
        on(updates::cancel); assertEquals(UpdateStep.Available, updates.step)
        on(updates::download); until("ready") { updates.step == UpdateStep.Ready }
        stalled.countDown(); ended.await(); until("only the new file is left") { File(directory, "update").list()!!.size == 1 }
        assertEquals(UpdateStep.Ready, updates.step); assertTrue(File(directory, "update").walk().any { it.isFile })
    }

    @Test fun theDailyLookDoesNotHoldUpADownload() {
        val looking = CountDownLatch(1); val answer = CountDownLatch(1); var looks = 0
        val updates = updates(object : UpdateSource {
            override fun releases(page: Int): JArray { if (looks++ > 0) { looking.countDown(); answer.await() }; return list(release("1.0.59")) }
            override fun download(update: Update, to: File, onBytes: (Long) -> Unit) = to.writeBytes(bytes)
        })
        on(updates::show); until("found") { updates.step == UpdateStep.Available }
        scope.launch { updates.watch() }; looking.await()
        on(updates::download); until("ready") { updates.step == UpdateStep.Ready }
        answer.countDown(); Thread.sleep(100)
        assertEquals(UpdateStep.Ready, updates.step)
    }

    @Test fun anInstallerThatCannotBeOpenedIsNotCalledFalse() {
        val fake = Fake(Prepared.Failed); val updates = updates(Source(), fake)
        on(updates::show); until("found") { updates.step == UpdateStep.Available }
        on(updates::download); until("said") { updates.step == UpdateStep.OpenFailed }
        assertEquals(emptyList(), File(directory, "update").list()!!.toList())
        on(updates::byHand); Thread.sleep(50); assertEquals(0, fake.opened, "it was not looked at, so it is not offered")
        on(updates::download); until("tried again") { updates.step == UpdateStep.OpenFailed }
    }

    @Test fun aFolderThatCannotBeReadDoesNotKeepTheRest() {
        val all = File(directory, "old"); val shut = File(all, "a-shut"); File(shut, "in").mkdirs(); File(all, "z.dmg").writeText("old"); File(all, "b/c").mkdirs()
        if (!shut.setReadable(false, false)) return // Windows has no such folders.
        try { all.clear(); assertEquals(listOf("a-shut"), all.list()!!.toList()) } finally { shut.setReadable(true) }
        all.clear(); assertFalse(all.exists())
    }

    @Test fun aReleaseBehindManyOfTheTabletAloneIsFound() {
        fun page(from: Int) = list(*Array(UpdateSource.PAGE) { release("1.0.${from - it}", name = "SHA256SUMS.txt") })
        var asked = 0
        val source = object : UpdateSource {
            override fun releases(page: Int) = run { asked++; if (page == 1) page(400) else list(release("1.0.300")) }
            override fun download(update: Update, to: File, onBytes: (Long) -> Unit) = Unit
        }
        updates(source).let { on(it::show); until("found") { it.step == UpdateStep.Available }; assertEquals("1.0.300", it.update?.version); assertEquals(2, asked) }
        // Older ones are not asked for.
        asked = 0; updates(source, current = "1.0.350").let { on(it::show); until("newest") { it.step == UpdateStep.Newest }; assertEquals(1, asked) }
    }

    @Test fun whatWasLeftIsRemovedWithoutFollowingLinks() {
        val outside = File(directory, "Applications/Other.app").apply { parentFile.mkdirs(); writeText("mine") }
        File(directory, "update/image").mkdirs(); File(directory, "update/image/old.dmg").writeText("old")
        Files.createSymbolicLink(File(directory, "update/image/Applications").toPath(), outside.parentFile.toPath())
        scope.launch { updates(Source()).watch() }
        until("removed") { !File(directory, "update").exists() }
        assertEquals("mine", outside.readText())
    }

    @Test fun aSlowCheckByItselfNeverUndoesWhatThePersonDid() {
        val slow = CountDownLatch(1); var asked = 0
        val updates = updates(Source({ asked++; slow.await(); throw IOException("offline") }))
        scope.launch { updates.watch() }; until("asked") { asked == 1 }
        on(updates::show); Thread.sleep(50); assertEquals(1, asked, "one at a time")
        slow.countDown(); until("the dialog is told") { updates.step == UpdateStep.CheckFailed }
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
        val running = ProcessBuilder("/bin/sleep", "1200").start() // longer than the disk images take on a busy computer
        val installer = MacInstaller(here, running.pid()); val update = Update("1.0.59", "x.dmg", 1, hash)
        assertEquals(Prepared.Refused, installer.prepare(image("other", "1.0.59", "com.example.other"), update, false), "another app")
        assertEquals(Prepared.Refused, installer.prepare(image("old", "1.0.57"), update, true), "another version")
        val image = image("new", "1.0.59")
        assertEquals(Prepared.ByHand, installer.prepare(image, update, true)); assertEquals(listOf("Tiny.app"), home.list()!!.toList())
        assertEquals(Prepared.Ready, installer.prepare(image, update, false))
        installer.tidy(); assertEquals(listOf("Tiny.app"), home.list()!!.toList()); assertEquals(Prepared.Ready, installer.prepare(image, update, false))
        installer.install(); Thread.sleep(400)
        try { assertTrue("1.0.58" in File(here, "Contents/Info.plist").readText(), "not while it runs") } finally { running.destroy() }
        val opened = File(directory, "opened")
        until("the new one opened") { opened.exists() && opened.readText().trim() == "1.0.59" }
        assertTrue("1.0.59" in File(here, "Contents/Info.plist").readText()); assertEquals(listOf("Tiny.app"), home.list()!!.toList())
        File(home, "Tiny.app").setWritable(false); assertEquals(Prepared.ByHand, installer.prepare(image, update, false), "may not be replaced"); File(home, "Tiny.app").setWritable(true)
    }
}
