package com.allient.folio.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.allient.folio.JArray
import com.allient.folio.JObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/** An installer of Folio for this computer that is newer than the one that runs. */
internal class Update(val version: String, val file: String, val size: Long, val sha256: String) {
    /** Built from the version, never taken from an answer, so that it can only be Folio's own release. */
    val address get() = "$RELEASES/download/v$version/$file"
    val notes get() = "$RELEASES/tag/v$version"

    companion object {
        private const val RELEASES = "https://github.com/allient/folio/releases"
        private const val MAX_SIZE = 1024L * 1024 * 1024
        private val VERSION = Regex("v(\\d{1,5}\\.\\d{1,5}\\.\\d{1,5})")
        private val HASH = Regex("sha256:([0-9a-f]{64})")

        fun newer(one: String, than: String): Boolean {
            val (a, b) = listOf(one, than).map { version -> version.split('.').map { it.toIntOrNull() ?: 0 } }
            return (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { 0 }.compareTo(b.getOrElse(it) { 0 }) }.firstOrNull { it != 0 } == 1
        }

        /** The newest of GitHub's [releases] that has an installer ending in [end]: most are of the tablet's app alone. Null when [current] is as new. */
        fun newest(releases: JArray, current: String, end: String): Update? = List(releases.length) { releases.optObject(it) }.filterNotNull()
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .mapNotNull { release ->
                val version = VERSION.matchEntire(release.optString("tag_name"))?.groupValues?.get(1) ?: return@mapNotNull null
                val files = release.optArray("assets") ?: return@mapNotNull null
                val file = List(files.length) { files.optObject(it) }.filterNotNull().firstOrNull { it.optString("name") == "Folio-Desktop-$version-$end" } ?: return@mapNotNull null
                val hash = HASH.matchEntire(file.optString("digest"))?.groupValues?.get(1) ?: return@mapNotNull null
                Update(version, file.optString("name"), file.optLong("size"), hash).takeIf { it.size in 1..MAX_SIZE && newer(version, current) }
            }.reduceOrNull { best, next -> if (newer(next.version, best.version)) next else best }

        /** How the name of the installer for this computer ends; null where Folio has none. */
        fun installerEnd(system: String = System.getProperty("os.name"), processor: String = System.getProperty("os.arch")) = when {
            system.startsWith("Mac") && processor == "aarch64" -> "mac-apple-silicon.dmg"
            system.startsWith("Windows") -> "windows.msi"
            else -> null
        }
    }
}

/** Where updates come from. Nothing about the person, the computer or the notes is sent. */
internal interface UpdateSource {
    /** GitHub's list of releases, as JSON. */
    fun releases(): JArray
    /** Writes the installer to [to] and tells after each piece how many bytes are here; that can throw to stop. */
    fun download(update: Update, to: File, onBytes: (Long) -> Unit)
}

internal object GitHubReleases : UpdateSource {
    private fun <T> get(address: String, read: (HttpURLConnection) -> T): T {
        val connection = URI(address).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000; connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "Folio")
        try {
            if (connection.responseCode != 200) throw IOException("Answer ${connection.responseCode}")
            return read(connection)
        } finally { connection.disconnect() }
    }

    override fun releases(): JArray = get("https://api.github.com/repos/allient/folio/releases?per_page=30") { connection ->
        val bytes = connection.inputStream.use { it.readNBytes(MAX_LIST + 1) }
        if (bytes.size > MAX_LIST) throw IOException("Too much")
        readJson("{\"all\":${bytes.decodeToString()}}").getArray("all")
    }

    override fun download(update: Update, to: File, onBytes: (Long) -> Unit) = get(update.address) { connection ->
        connection.inputStream.use { from -> to.outputStream().use { target ->
            val buffer = ByteArray(64 * 1024); var all = 0L
            while (true) {
                val read = from.read(buffer); if (read < 0) break
                all += read; if (all > update.size) throw IOException("More than promised")
                target.write(buffer, 0, read); onBytes(all)
            }
        } }
    }

    private const val MAX_LIST = 8 * 1024 * 1024
}

/** Puts a downloaded installer in place of the Folio that runs. */
internal interface Installer {
    /** Gets everything ready while Folio is still open. False when it can only be done by hand. */
    fun prepare(file: File, update: Update): Boolean
    /** Starts what replaces Folio once this process has ended, and opens the new one. */
    fun install()
    /** Opens the installer for the person to go on. */
    fun byHand(file: File)
}

internal enum class UpdateStep { Idle, Checking, Newest, Available, Downloading, Preparing, Ready, ByHand, CheckFailed, DownloadFailed }

/** Looks for new versions of Folio, by itself once a day unless the person turns that off, and installs one when asked. */
internal class Updates(private val settings: ViewSettings, private val directory: File?, private val scope: CoroutineScope, private val source: UpdateSource = GitHubReleases,
                       val current: String? = System.getProperty("jpackage.app-version"), private val installer: Installer? = Installers.ofThisApp(), private val end: String? = Update.installerEnd()) {
    var step by mutableStateOf(UpdateStep.Idle); private set
    /** The newer version that was found. */
    var update by mutableStateOf<Update?>(null); private set
    var progress by mutableStateOf(0f); private set
    /** The dialog about updates is open. */
    var open by mutableStateOf(false); private set
    private var auto by mutableStateOf(settings["updates"] != "off")
    /** Look for new versions without being asked. */
    var automatic get() = auto; set(value) { auto = value; settings["updates"] = if (value) "on" else "off" }
    private var file: File? = null
    private var work: Job? = null
    /** The version whose installation was started last time and did not take: then the person does it. */
    private val missed = settings["installing"]?.takeIf { it.isNotEmpty() && current != null && Update.newer(it, current) }

    fun show() { open = true; if (step in listOf(UpdateStep.Idle, UpdateStep.Newest, UpdateStep.CheckFailed)) check() }
    fun hide() { open = false; if (step in listOf(UpdateStep.CheckFailed, UpdateStep.Newest)) step = UpdateStep.Idle }

    /** Runs as long as Folio: looks now and then once a day. A copy that was not installed has nothing to update. */
    suspend fun watch() {
        if (current == null || end == null) return
        withContext(Dispatchers.IO) { directory?.deleteRecursively() }
        while (true) {
            if (automatic && update == null && step == UpdateStep.Idle) look(quietly = true)
            delay(DAY_MS)
        }
    }

    fun check() { if (work?.isActive != true) work = scope.launch { look(quietly = false) } }

    /** [quietly]: without a word when there is nothing new or no internet. */
    private suspend fun look(quietly: Boolean) {
        if (!quietly) step = UpdateStep.Checking
        val failed = try {
            update = end?.let { end -> withContext(Dispatchers.IO) { Update.newest(source.releases(), current ?: "0", end) } }; false
        } catch (error: CancellationException) { throw error } catch (_: Exception) { true }
        step = when {
            failed -> if (quietly && !open) UpdateStep.Idle else UpdateStep.CheckFailed
            update != null -> UpdateStep.Available
            else -> if (quietly && !open) UpdateStep.Idle else UpdateStep.Newest
        }
    }

    fun download() {
        val wanted = update ?: return
        if (work?.isActive == true) return
        step = UpdateStep.Downloading; progress = 0f
        work = scope.launch {
            val target = File(directory ?: return@launch, wanted.file)
            step = try {
                withContext(Dispatchers.IO) {
                    target.parentFile.mkdirs()
                    var told = 0L
                    source.download(wanted, target) { bytes ->
                        ensureActive()
                        if (bytes - told > wanted.size / 200) { told = bytes; scope.launch { progress = bytes / wanted.size.toFloat() } }
                    }
                    if (target.length() != wanted.size || sha256(target) != wanted.sha256) throw IOException("The file is not the one that was published")
                }
                file = target; step = UpdateStep.Preparing
                val ready = withContext(Dispatchers.IO) { missed != wanted.version && current != null && runCatching { installer?.prepare(target, wanted) }.getOrNull() == true }
                if (ready) UpdateStep.Ready else UpdateStep.ByHand
            } catch (error: CancellationException) { target.delete(); throw error } catch (_: Exception) { target.delete(); UpdateStep.DownloadFailed }
        }
    }
    fun cancel() { work?.cancel(); work = null; step = UpdateStep.Available }

    /** Closes Folio with [leave] and opens the new version. */
    fun install(leave: () -> Unit) {
        val wanted = update ?: return
        if (step != UpdateStep.Ready) return
        settings["installing"] = wanted.version
        try { installer!!.install() } catch (_: Exception) { step = UpdateStep.ByHand; return }
        leave()
    }
    fun byHand() { file?.let { file -> scope.launch(Dispatchers.IO) { runCatching { installer?.byHand(file) } } } }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256"); val buffer = ByteArray(64 * 1024)
        file.inputStream().use { while (true) { val read = it.read(buffer); if (read < 0) break; digest.update(buffer, 0, read) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object { const val DAY_MS = 24 * 60 * 60 * 1000L }
}

internal object Installers {
    /** Null for a copy that was not installed, as one run from its source. */
    fun ofThisApp(program: String? = System.getProperty("jpackage.app-path"), system: String = System.getProperty("os.name")): Installer? = when {
        program == null -> null
        system.startsWith("Mac") -> File(program).parentFile?.parentFile?.parentFile?.takeIf { it.name.endsWith(".app") }?.let { MacInstaller(it) }
        system.startsWith("Windows") -> WindowsInstaller
        else -> null
    }
}

/** Replaces [app] with the one in a disk image. The process [pid] is waited for. */
internal class MacInstaller(private val app: File, private val pid: Long = ProcessHandle.current().pid()) : Installer {
    // Beside the app, so that taking its place is only a change of names.
    private val next = File(app.parentFile, ".${app.nameWithoutExtension}-new.app")
    private val before = File(app.parentFile, ".${app.nameWithoutExtension}-old.app")

    override fun prepare(file: File, update: Update): Boolean {
        // Opened from the disk image, or not moved since it was downloaded: there is nothing to replace.
        if (app.path.startsWith("/Volumes/") || "/AppTranslocation/" in app.path || !app.canWrite() || !app.parentFile.canWrite()) return false
        val mount = File(file.parentFile, "image").apply { mkdirs() }
        run("/usr/bin/hdiutil", "attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", mount.path, file.path) ?: return false
        try {
            val new = mount.listFiles { inside -> inside.name.endsWith(".app") }?.singleOrNull() ?: return false
            fun about(of: File, key: String) = run("/usr/bin/plutil", "-extract", key, "raw", "-o", "-", File(of, "Contents/Info.plist").path)?.trim()
            if (about(new, "CFBundleIdentifier").let { it == null || it != about(app, "CFBundleIdentifier") } || about(new, "CFBundleShortVersionString") != update.version) return false
            run("/usr/bin/codesign", "--verify", "--deep", "--strict", new.path) ?: return false
            // Once Folio is signed by its maker, only the same maker can replace it.
            if (maker(app).let { it != null && it != maker(new) }) return false
            next.deleteRecursively()
            run("/usr/bin/ditto", new.path, next.path) ?: return false.also { next.deleteRecursively() }
            return true
        } finally { run("/usr/bin/hdiutil", "detach", "-force", mount.path) }
    }

    private fun maker(of: File) = run("/usr/bin/codesign", "-dv", of.path)?.lines()?.firstOrNull { it.startsWith("TeamIdentifier=") }?.substringAfter('=')?.takeIf { it != "not set" }

    override fun install() {
        ProcessBuilder("/bin/sh", "-c", SWAP, "folio", pid.toString(), app.path, next.path, before.path)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    }

    override fun byHand(file: File) { run("/usr/bin/open", file.path) }

    private fun run(vararg command: String): String? {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        process.outputStream.close()
        val said = process.inputStream.bufferedReader().readText()
        return said.takeIf { process.waitFor() == 0 }
    }

    private companion object {
        /** Whatever fails, a whole app is left in its place and is opened. -n: an assistant may be running the same program. */
        val SWAP = """
            tries=0
            while kill -0 "$1" 2>/dev/null; do tries=$((tries + 1)); [ ${'$'}tries -gt 300 ] && exit 1; sleep 0.2; done
            rm -rf "$4"
            if mv "$2" "$4"; then
              if mv "$3" "$2"; then rm -rf "$4"; else mv "$4" "$2"; fi
            fi
            rm -rf "$3"
            open -n "$2"
        """.trimIndent()
    }
}

/** Windows' own installer replaces the version that is there, after asking the person. */
internal object WindowsInstaller : Installer {
    private var file: File? = null
    override fun prepare(file: File, update: Update): Boolean { this.file = file; return true }
    override fun install() = byHand(file!!)
    override fun byHand(file: File) { ProcessBuilder("msiexec", "/i", file.path).start() }
}
