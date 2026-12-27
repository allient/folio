package com.allient.folio.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.allient.folio.JObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.LocalTime
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

/**
 * The way in for assistants (MCP): off until the person turns it on, and open only while Folio is. It is a socket file in a
 * folder only this account can enter, never a network port. [McpBridge] is the other end.
 */
internal class Assistants(private val state: DesktopState, private val settings: ViewSettings, private val socket: Path?, scope: CoroutineScope, downloads: File = File(System.getProperty("user.home"), "Downloads")) {
    /** Assistants may read the notes that show here. */
    var reading by mutableStateOf(settings[SETTING] in setOf(READ, ACT)); private set
    /** They may also do things with Folio. */
    var acting by mutableStateOf(settings[SETTING] == ACT); private set
    /** They may also suggest text for a note. Nothing is added before the person says yes on the tablet. */
    var suggesting by mutableStateOf(reading && settings[SUGGESTING] == "on"); private set
    /** The way in could not be opened. */
    var failed by mutableStateOf(false); private set
    /** What was read last, and when. */
    var last by mutableStateOf<Pair<String, LocalTime>?>(null); private set

    private val window = scope.coroutineContext.minusKey(Job)
    private val tools = AssistantTools(state, window, downloads, { suggesting }) { last = it to LocalTime.now() }
    private var server: ServerSocketChannel? = null
    private val places = Semaphore(8)

    init { if (reading) open() }

    fun allow(reading: Boolean, acting: Boolean = false, suggesting: Boolean = false) {
        this.reading = reading; this.acting = reading && acting; this.suggesting = reading && suggesting
        settings[SUGGESTING] = if (this.suggesting) "on" else "off"
        settings[SETTING] = if (this.acting) ACT else if (reading) READ else "off"
        if (reading) open() else close()
        if (!this.suggesting) state.withdrawSuggestion()
    }

    private fun open() {
        if (server != null || socket == null) return
        failed = try { listen(socket); false } catch (_: IOException) { true } catch (_: UnsupportedOperationException) { true }
    }

    private fun listen(at: Path) {
        Files.createDirectories(at.parent)
        // Windows gives the app's data folder to its owner alone already.
        if (Files.getFileStore(at.parent).supportsFileAttributeView("posix")) Files.setPosixFilePermissions(at.parent, PosixFilePermissions.fromString("rwx------"))
        // One left by a run that was killed is removed; one that answers belongs to another open Folio.
        val taken = runCatching { SocketChannel.open(StandardProtocolFamily.UNIX).use { it.connect(UnixDomainSocketAddress.of(at)) } }.isSuccess
        if (taken) throw IOException("Another Folio is open")
        Files.deleteIfExists(at)
        val mine = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        try { mine.bind(UnixDomainSocketAddress.of(at)) } catch (error: Exception) { mine.close(); throw error }
        server = mine
        thread(isDaemon = true, name = "assistants") {
            while (true) {
                val call = try { mine.accept() } catch (_: IOException) { break }
                places.acquire()
                thread(isDaemon = true, name = "assistant") { try { call.use(::serve) } catch (_: IOException) { } finally { places.release() } }
            }
        }
    }

    fun close() {
        val mine = server ?: return
        server = null
        mine.close(); runCatching { Files.deleteIfExists(socket!!) }
    }

    private fun serve(call: SocketChannel) {
        val request = Channels.newInputStream(call).line(McpBridge.MAX_REQUEST) ?: return
        val answer = try { answer(readJson(request)) } catch (_: Exception) { toolText("Folio could not do this.", error = true) } catch (_: OutOfMemoryError) { toolText("This is too big for Folio to do now.", error = true) }
        val bytes = ByteBuffer.wrap("$answer\n".toByteArray())
        while (bytes.hasRemaining()) call.write(bytes)
    }

    private fun answer(request: JObject): JObject {
        val tool = AssistantTool.entries.firstOrNull { it.id == request.opt("name") } ?: return toolText("Unknown tool", error = true)
        val missing = when (tool.needs) { Permission.Read -> null; Permission.Act -> "Use Folio".takeIf { !acting }; Permission.Suggest -> "Suggest additions".takeIf { !suggesting } }
        if (missing != null) return toolText("The person has not allowed this. They can turn on “$missing” in File → Connect an assistant.", error = true)
        val done = try { runBlocking { tools.run(tool, request.optObject("arguments") ?: JObject()) } } catch (problem: ToolProblem) { return toolText(problem.message!!, error = true) }
        // Turned off while it was being read.
        return if (reading) done else toolText("The person turned this off.", error = true)
    }

    companion object {
        private const val SETTING = "assistants"
        private const val SUGGESTING = "assistants-suggest"
        private const val READ = "read"
        private const val ACT = "act"
        fun socket(data: File): Path = File(data, "assistants/folio.sock").toPath()
    }
}

/** How assistants start this very Folio: [words] is the program and its arguments. */
internal class AssistantCommand(private val words: List<String>, private val windows: Boolean = System.getProperty("os.name").startsWith("Windows")) {
    /** On a Mac, opened from the disk image or not moved since it was downloaded: the program is not there for long. */
    val passing = words.first().let { it.startsWith("/Volumes/") || "/AppTranslocation/" in it }
    private val line = words.joinToString(" ") { word ->
        when { word.all { it.isLetterOrDigit() || it in "/\\:._-" } -> word; windows -> "\"$word\""; else -> "'" + word.replace("'", "'\\''") + "'" }
    }
    private fun quoted(word: String) = "\"" + word.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    val claudeCode = "claude mcp add --scope user folio -- $line"
    val codex = "codex mcp add folio -- $line"
    val file = """
        {
          "mcpServers": {
            "folio": {
              "command": ${quoted(words.first())},
              "args": [${words.drop(1).joinToString(transform = ::quoted)}]
            }
          }
        }
    """.trimIndent()
    /** For an assistant that sets itself up. In English, whatever language Folio speaks: it is not the person who reads it. */
    val instructions = """
Set up the MCP server of Folio, my handwritten notes app, so that you can use it.

It is a local stdio server that is part of the app on this computer. There is nothing to download.
- Name: folio
- Command: ${words.first()}
- Arguments: ${words.drop(1).joinToString(" ")}

Add it for my user account, the way your app adds MCP servers:
- Claude Code: $claudeCode
- Codex: $codex
- Apps with a JSON settings file (Claude Desktop, Cursor and others): merge this in and keep everything else that is there:
$file

Then tell me if I have to restart you. To check it, call the tool list_notes. It answers only while Folio is open and "Read notes" is on in File > Connect an assistant. Change nothing else.
""".trim()

    companion object {
        /** The installed app, or the Java that runs it while it is developed. */
        fun ofThisApp(): AssistantCommand = AssistantCommand(System.getProperty("jpackage.app-path")?.let { listOf(it, McpBridge.ARGUMENT) }
            ?: listOf(File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "com.allient.folio.desktop.MainKt", McpBridge.ARGUMENT))
    }
}

/** The one line the other side sends, or null when it is cut off or longer than [most]. It never waits for the other side to close: on Windows that is sometimes not told. */
internal fun InputStream.line(most: Int = Int.MAX_VALUE): String? {
    val line = ByteArrayOutputStream(); val piece = ByteArray(8192)
    while (line.size() <= most) {
        val read = read(piece); if (read < 0) return null
        line.write(piece, 0, read)
        if (piece[read - 1] == '\n'.code.toByte()) return line.toString(Charsets.UTF_8).dropLast(1)
    }
    return null
}
