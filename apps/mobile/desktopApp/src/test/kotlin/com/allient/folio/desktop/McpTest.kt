package com.allient.folio.desktop

import com.allient.folio.JObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Image
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What an assistant sees: the protocol, and the tools through the socket as `Folio --mcp` uses it. */
class McpTest {
    // Short, because the path of a socket may have about 100 characters.
    private val directory = createTempDirectory("mcp").toFile()
    private val workspace = Workspace(directory)
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val downloads = File(directory, "downloads")
    private val settings = File(directory, "view.properties")
    private val socket = Assistants.socket(directory)
    private val state = DesktopState(workspace, KeptLibrary(File(directory, "kept"), MemoryVault()), scope)
    private var assistants = Assistants(state, ViewSettings(settings), socket, scope, downloads)

    @AfterTest fun clean() { assistants.close(); scope.cancel(); workspace.close(); directory.deleteRecursively() }

    private val server = McpServer { McpBridge.ask(socket, it) }
    private fun ask(method: String, params: String = "{}") = readJson(server.answer("""{"jsonrpc":"2.0","id":7,"method":"$method","params":$params}""")!!).also { assertEquals(7, it.optInt("id")) }
    private fun use(tool: String, arguments: String = "{}") = ask("tools/call", """{"name":"$tool","arguments":$arguments}""").getObject("result")
    private fun JObject.words() = getArray("content").getObject(0).getString("text")
    private fun read(tool: String, arguments: String = "{}") = use(tool, arguments).let { assertFalse(it.optBoolean("isError"), it.words()); readJson(it.words()) }
    private fun refused(tool: String, arguments: String = "{}") = use(tool, arguments).let { assertTrue(it.optBoolean("isError")); it.words() }
    private fun open() = runBlocking { state.open(SampleLibrary.write(directory)).join() }
    /** A file's notes and folders get new ids when it is opened. */
    private fun id(name: String) = state.library!!.run { notebooks.firstOrNull { it.title == name }?.id ?: folders.first { it.name == name }.id }

    @Test fun olderAndNewerClientsAreBothAnswered() {
        for ((asked, given) in listOf("2025-06-18" to "2025-06-18", "2025-11-25" to "2025-11-25", "1999-01-01" to "2025-11-25", "2026-07-28" to "2025-11-25")) {
            val hello = ask("initialize", """{"protocolVersion":"$asked","capabilities":{},"clientInfo":{"name":"t","version":"1"}}""").getObject("result")
            assertEquals(given, hello.getString("protocolVersion")); assertEquals("folio", hello.getObject("serverInfo").getString("name")); assertFalse(hello.has("resultType"))
        }
        assertNull(server.answer("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        val meta = """{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}"""
        val found = ask("server/discover", meta).getObject("result")
        assertEquals("complete", found.getString("resultType")); assertEquals("2026-07-28", found.getArray("supportedVersions").getString(0)); assertEquals("public", found.getString("cacheScope"))
        assertEquals("complete", ask("tools/list", meta).getObject("result").getString("resultType"))
        assertFalse(ask("tools/list").getObject("result").has("resultType"))
        val old = ask("tools/list", """{"_meta":{"io.modelcontextprotocol/protocolVersion":"1900-01-01"}}""").getObject("error")
        assertEquals(-32022, old.getInt("code")); assertEquals("1900-01-01", old.getObject("data").getString("requested"))
        assertEquals("""{"jsonrpc":"2.0","id":"a\"b","result":{}}""", server.answer("""{"jsonrpc":"2.0","id":"a\"b","method":"ping"}"""))
        assertEquals(-32601, ask("resources/list").getObject("error").getInt("code"))
        assertEquals(-32602, ask("tools/call", """{"name":"delete_note"}""").getObject("error").getInt("code"))
        for ((line, code) in listOf("nonsense" to -32700, "[]" to -32700, "{}" to -32600, """{"id":{},"method":"ping"}""" to -32600)) assertEquals(code, readJson(server.answer(line)!!).getObject("error").getInt("code"), line)
    }

    @Test fun everyToolIsDescribed() {
        val tools = ask("tools/list").getObject("result").getArray("tools")
        assertEquals(AssistantTool.entries.size, tools.length)
        for (i in 0 until tools.length) tools.getObject(i).run {
            assertTrue(getString("description").length > 20); assertEquals("object", getObject("inputSchema").getString("type"))
            assertEquals(getString("name") in setOf("open_note", "save_pdf", "add_to_tablet"), !getObject("annotations").optBoolean("readOnlyHint", true))
        }
    }

    @Test fun nothingIsReadUntilThePersonAllowsIt() {
        open()
        assertTrue("File → Connect an assistant" in refused("list_notes")); assertFalse(Files.exists(socket))
        assistants.allow(true)
        assertEquals(3, read("list_notes").getInt("total"))
        if (Files.getFileStore(socket.parent).supportsFileAttributeView("posix")) assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(socket.parent)))
        for (act in listOf("open_note", "save_pdf", "add_to_tablet")) assertTrue("Use Folio" in refused(act, """{"note_id":"heart"}"""))
        assertNull(state.notebook); assertFalse(downloads.exists())
        // It is remembered, and a second open Folio does not take the place of the first.
        val second = Assistants(state, ViewSettings(settings), socket, scope, downloads)
        assertTrue(second.reading && !second.acting && second.failed); second.close()
        assertEquals(3, read("list_notes").getInt("total"))
        assistants.allow(false)
        refused("list_notes"); assertFalse(Files.exists(socket)); assertFalse(Assistants(state, ViewSettings(settings), null, scope).reading)
        // What a killed run left behind does not keep it closed.
        Files.createFile(socket); assistants.allow(true); assertFalse(assistants.failed); read("list_notes")
    }

    @Test fun notesAreFoundReadAndSeen() {
        assistants.allow(true)
        assertTrue("No notes are open" in refused("list_notes"))
        open()
        val folders = read("list_folders").getArray("folders")
        assertEquals("Medicine / Cardiology", folders.getObject(1).getString("path")); assertEquals(2, folders.getObject(0).getInt("notes"))
        fun titles(arguments: String) = read("list_notes", arguments).getArray("notes").let { notes -> (0 until notes.length).map { notes.getObject(it).getString("title") }.toSet() }
        assertEquals(setOf("Heart", "Big map", "Slides"), titles("{}")); assertEquals(setOf("Heart", "Slides"), titles("""{"folder_id":"${id("Medicine")}"}"""))
        assertEquals(setOf("Slides"), titles("""{"query":"electro"}""")); assertEquals(1, titles("""{"limit":1,"offset":2}""").size); assertEquals(emptySet(), titles("""{"favorites":true}"""))
        refused("list_notes", """{"folder_id":"none"}"""); refused("read_note", """{"note_id":"gone"}"""); refused("read_note", """{"note_id":"${id("Heart")}","first_page":4}""")

        val heart = read("read_note", """{"note_id":"${id("Heart")}"}"""); val pages = heart.getArray("pages")
        assertEquals(3, pages.length); assertFalse(heart.has("next_page")); assertEquals(12, pages.getObject(0).getInt("strokes")); assertEquals("Pen", pages.getObject(0).getArray("text").getString(0))
        assertEquals("Cardiología नमस्ते 你好", pages.getObject(1).getArray("text").getString(0))
        assertTrue("println(\"Folio\")" in pages.getObject(1).getArray("notes").getObject(1).getString("code"))
        assertEquals("Heart", assistants.last?.first)

        fun picture(arguments: String) = use("view_page", arguments).let { Image.makeFromEncoded(Base64.getDecoder().decode(it.getArray("content").getObject(1).getString("data"))) }
        picture("""{"note_id":"${id("Heart")}","page":2}""").let { assertEquals(1568, it.height); assertEquals(980, it.width) }
        picture("""{"note_id":"${id("Heart")}","page":1,"left":0.5,"top":0,"right":1,"bottom":0.2}""").let { assertEquals(1568, it.width) }
        assertEquals(1568, picture("""{"note_id":"${id("Big map")}"}""").let { maxOf(it.width, it.height) })
        for (bad in listOf(""""page":0""", """"page":9""", """"left":2""", """"left":0.5,"right":0.5""")) refused("view_page", """{"note_id":"${id("Heart")}",$bad}""")
    }

    @Test fun handwritingIsFoundOnceTheTabletReadIt() = SampleTablet(directory).use { tablet ->
        fun until(what: String, done: () -> Boolean) { val end = System.nanoTime() + 15_000_000_000; while (!done()) { if (System.nanoTime() > end) error(what); Thread.sleep(10) } }
        assistants.allow(true); tablet.compared.countDown()
        state.get(FoundTablet("t", "127.0.0.1", tablet.server.port))
        until("asked") { val question = state.getting as? Getting.Comparing; if (question?.readable == true) state.sameCode(question); question?.agreed == true }
        until("the notes") { state.connection?.fraction == 1f }
        read("list_notes", """{"query":"milk"}""").let { assertEquals(0, it.getInt("total")); assertTrue("Search handwriting" in it.getString("handwriting")) }
        val page = tablet.notes.first { it.id == "heart" }.pages[1].id
        tablet.handwriting = mapOf("heart" to mapOf(page to "buy milk")); tablet.share()
        until("told") { state.library!!.readsHandwriting }
        read("list_notes", """{"query":"milk"}""").let { found -> assertFalse(found.has("handwriting")); assertEquals("[2]", found.getArray("notes").getObject(0).getArray("found_on_pages").toString()) }
        val pages = read("read_note", """{"note_id":"heart"}""").getArray("pages")
        assertEquals("buy milk", pages.getObject(1).getString("handwriting")); assertFalse(pages.getObject(0).has("handwriting"))
    }

    @Test fun everyQuestionOfManyIsAnswered() {
        open(); assistants.allow(true)
        repeat(500) { assertEquals(3, read("list_notes").getInt("total")) }
    }

    /** As on Windows, where the end of the connection is sometimes not told. */
    @Test fun anAnswerCountsWithoutTheEndOfTheConnection() {
        val server = java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)
        Files.createDirectories(socket.parent); server.use {
            it.bind(java.net.UnixDomainSocketAddress.of(socket))
            var held: java.nio.channels.SocketChannel? = null
            kotlin.concurrent.thread(isDaemon = true) { held = it.accept().also { call -> call.write(java.nio.ByteBuffer.wrap("{\"a\":1}\n".toByteArray())) } }
            assertEquals("{\"a\":1}", java.util.concurrent.CompletableFuture.supplyAsync { McpBridge.ask(socket, readJson("{}")) }.get(10, java.util.concurrent.TimeUnit.SECONDS))
            held?.close()
        }
    }

    @Test fun withPermissionItOpensNotesAndSavesPdfs() {
        open(); assistants.allow(true, true)
        assertFalse(use("open_note", """{"note_id":"${id("Heart")}"}""").optBoolean("isError")); assertEquals("Heart", state.notebook?.title)
        assertEquals("Heart", read("get_open_note").getObject("computer").getString("title"))
        repeat(2) { assertTrue(use("save_pdf", """{"note_id":"${id("Heart")}","pages":[1,3]}""").words().startsWith("Saved $downloads")) }
        assertEquals(setOf("Heart (1_ 3).pdf", "Heart (1_ 3) (2).pdf"), downloads.list()!!.toSet())
        assertTrue(downloads.listFiles()!!.all { it.readText(Charsets.ISO_8859_1).startsWith("%PDF") })
        refused("save_pdf", """{"note_id":"${id("Heart")}","pages":[4]}"""); assertEquals(2, downloads.list()!!.size)
        assertTrue("No tablet" in refused("add_to_tablet", """{"path":"/etc/hosts"}"""))
        assistants.allow(true, false); refused("open_note", """{"note_id":"${id("Big map")}"}"""); assertEquals("Heart", state.notebook?.title)
    }

    @Test fun theBridgeAnswersLineByLineAndEndsWithItsInput() {
        open(); assistants.allow(true)
        val out = ByteArrayOutputStream()
        McpBridge.serve("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}

{"jsonrpc":"2.0","method":"notifications/initialized"}
{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"read_note","arguments":{"note_id":"${id("Heart")}"}}}
""".byteInputStream(), out) { McpBridge.ask(socket, it) }
        assertEquals(setOf(1, 2), out.toString(Charsets.UTF_8).trimEnd().lines().map { readJson(it).getInt("id") }.toSet())
        assertTrue("Remember the mitral valve" in out.toString(Charsets.UTF_8))
    }

    @Test fun theCommandsFitTheirShells() {
        val mac = AssistantCommand(listOf("/Applications/My Folio's.app/Contents/MacOS/Folio", "--mcp"), windows = false)
        assertEquals("claude mcp add --scope user folio -- '/Applications/My Folio'\\''s.app/Contents/MacOS/Folio' --mcp", mac.claudeCode)
        val windows = AssistantCommand(listOf("C:\\Program Files\\Folio\\Folio.exe", "--mcp"), windows = true)
        assertEquals("codex mcp add folio -- \"C:\\Program Files\\Folio\\Folio.exe\" --mcp", windows.codex)
        val entry = readJson(windows.file).getObject("mcpServers").getObject("folio")
        assertEquals("C:\\Program Files\\Folio\\Folio.exe", entry.getString("command")); assertEquals("--mcp", entry.getArray("args").getString(0))
        assertTrue(windows.codex in windows.instructions && windows.file in windows.instructions)
        assertTrue(AssistantCommand(listOf("/Volumes/Folio/Folio.app/Contents/MacOS/Folio")).passing); assertFalse(mac.passing)
    }
}
