package com.allient.folio

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.allient.folio.home.LibrarySettings
import com.allient.folio.link.LINK_SERVICE
import com.allient.folio.link.LinkAsk
import com.allient.folio.link.LinkReply
import com.allient.folio.link.LinkServer
import com.allient.folio.link.PairedDevice
import com.allient.folio.link.TabletSide
import com.allient.folio.link.ViewReply
import com.allient.folio.link.hex
import com.allient.folio.link.unhex
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.delay

/** The computers that may get the notes without asking again. In the app's private storage, never in a backup. */
internal class PairedComputers(context: Context) {
    private val file = File(context.noBackupFilesDir, "computers")

    /** One line each: id, secret, name. */
    @Synchronized fun all(): List<PairedDevice> = runCatching {
        file.readLines().mapNotNull { line -> line.split(' ', limit = 3).takeIf { it.size == 3 }?.let { (id, secret, name) -> PairedDevice(id, name, secret.unhex()) } }
    }.getOrDefault(emptyList())

    @Synchronized fun add(device: PairedDevice) = write((all().filter { it.id != device.id } + device).takeLast(16))
    @Synchronized fun forget(id: String) = write(all().filter { it.id != id })
    private fun write(devices: List<PairedDevice>) = file.writeText(devices.joinToString("\n") { "${it.id} ${it.secret.hex()} ${it.name}" })
}

internal sealed interface LinkState {
    data object Waiting : LinkState
    /** [reply] belongs to this question only, so a late tap never answers the next one. */
    data class Asking(val computer: String, val code: String, val reply: CompletableFuture<Boolean> = CompletableFuture()) : LinkState
    data class Connected(val computer: String) : LinkState
    data object Failed : LinkState
    data object Blocked : LinkState
}

/** This device's address on the local network. */
internal fun localAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
        .sortedByDescending { it.name.startsWith("wlan") || it.name.startsWith("eth") }
        .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

/**
 * **Show on a computer**: Folio for Mac and Windows shows all notes, live. New computers are let in only while the screen for it
 * is [open]; with one connected the sharing goes on without it, until the person stops it or leaves Folio. The computer gets
 * only what it does not have yet ([LibraryFeed]), can send books, and can change nothing here. What it suggests for one of the
 * [notes] is added only by the person's yes on this device ([SuggestionDesk]). [books] starts telling what is marked in the books.
 *
 * State and the public functions belong to the main thread; [Sharing] is called by the server.
 */
internal class ComputerLink(private val context: Context, private val post: (() -> Unit) -> Unit,
                            private val importNotebook: (File, Boolean, String?) -> ReceivedFile = { _, _, _ -> ReceivedFile.Refused },
                            private val books: (((List<SharedBook>) -> Unit) -> AutoCloseable)? = null, notes: SuggestedNotes? = null, private val importBook: (File, String?) -> Boolean) {
    var state by mutableStateOf<LinkState>(LinkState.Waiting); private set
    var address by mutableStateOf<String?>(null); private set
    var computers by mutableStateOf<List<PairedDevice>>(emptyList()); private set
    var running by mutableStateOf(false); private set
    var open by mutableStateOf(false); private set
    /** As [BrowserShare.signInDialog]. */
    var signInDialog by mutableStateOf(false)
    private val paired = PairedComputers(context)
    private var sharing: Sharing? = null
    private val server get() = sharing?.server
    private var announced: NsdManager.RegistrationListener? = null
    private val application = context.applicationContext as Application
    private var leaving: LeavingFolio? = null
    /** When the question on the screen came up. */
    private var askedAt = 0L

    /** What the server's threads read: replaced as a whole, never changed. */
    @Volatile private var shared = SharedLibrary(emptyList(), LibrarySettings(), null)
    /** Makes [shared] with what is known of the books. */
    private var withBooks: (List<SharedBook>?) -> SharedLibrary = { SharedLibrary(emptyList(), LibrarySettings(), null, books = it, suggestions = desk != null) }
    private var marked: List<SharedBook>? = null
    private var reading: AutoCloseable? = null
    /** Asks the person about what the computer suggests; null where nothing can be suggested. */
    val desk: SuggestionDesk? = notes?.let(::SuggestionDesk)
    private fun share() { shared = withBooks(marked); server?.changed() }

    val name: String = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    fun start() {
        if (sharing != null) return
        computers = paired.all(); state = LinkState.Waiting
        val next = try { Sharing() } catch (_: java.io.IOException) { state = LinkState.Failed; return }
        ReceivedBooks.clean(context)
        sharing = next; next.server.start(); running = true; current = this; idle.begin()
        reading = books?.invoke { now -> next.tell { marked = now; share() } }
        share()
        leaving = LeavingFolio(::stop).also(application::registerActivityLifecycleCallbacks)
        refreshAddress()
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            // The address on the screen still works.
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        val info = NsdServiceInfo().apply { serviceName = name; serviceType = LINK_SERVICE; port = next.server.port }
        runCatching { context.getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onSuccess { announced = listener }
    }

    /** The device may join another network while the screen is open. */
    fun refreshAddress() { address = server?.let { server -> localAddress()?.let { "$it:${server.port}" } } }

    /** As in [BrowserShare]; with its screen open the person is still at it. */
    private val idle = IdleStop(IdleStop.LIMIT_MS) { if (open) false else { stop(); true } }

    fun stop() {
        idle.end()
        announced?.let { runCatching { context.getSystemService(NsdManager::class.java).unregisterService(it) } }
        announced = null
        leaving?.let(application::unregisterActivityLifecycleCallbacks); leaving = null
        val ended = server; sharing = null; ended?.close()
        reading?.close(); reading = null; marked = null; desk?.forget()
        (state as? LinkState.Asking)?.reply?.complete(false)
        if (current === this) current = null
        running = false; connected = null; state = LinkState.Waiting
    }

    fun show() { open = true; if (allowed(context)) start() }
    /** The screen was closed: that ends a sharing nobody uses. */
    fun hide() {
        open = false
        (state as? LinkState.Asking)?.let { answer(it, false) }
        if (connected == null) stop()
    }
    private var connected: PairedDevice? = null

    /** Called on every change of the library or of the note on the screen ([live]). */
    fun update(notes: List<Notebook>, library: LibrarySettings, live: String?, handwriting: Map<String, Map<String, String>> = emptyMap()) {
        withBooks = { SharedLibrary(notes, library, live, handwriting, it, suggestions = desk != null) }; share()
    }

    /** The person's answer to [LinkState.Asking]. A yes counts only once the question was there long enough to read, as in [BrowserShare.answer]. */
    fun answer(question: LinkState.Asking, yes: Boolean) {
        if (state !== question || yes && SystemClock.elapsedRealtime() - askedAt < BrowserShare.READING_MS) return
        question.reply.complete(yes); state = resting()
    }
    private fun resting() = connected?.let { LinkState.Connected(it.name) } ?: LinkState.Waiting
    /** The computer needs a code again; if it is connected now, that ends too. */
    fun forget(id: String) {
        paired.forget(id); computers = paired.all()
        server?.forget(id)
    }

    /** One run of the server, whose threads call this. What a run that was stopped still says is not heard: another may be on. */
    private inner class Sharing : TabletSide {
        val server = LinkServer(this)
        private val feed = LibraryFeed { path -> File(path).takeIf { it.isFile }?.run { "${length()} ${lastModified()}" } }
        /** How suggestions ended, with the call each came in: only the computer that asked may be told. */
        private val ends = java.util.concurrent.ConcurrentLinkedQueue<Pair<Int, SuggestionAnswer>>()
        @Volatile private var call = 0
        fun tell(what: () -> Unit) = post { if (sharing === this) what() }
        override val name get() = this@ComputerLink.name
        override fun paired() = paired.all()
        override fun remember(device: PairedDevice) { paired.add(device); tell { computers = paired.all() } }
        override fun approve(name: String, code: String, gone: () -> Boolean): Boolean {
            val question = LinkState.Asking(name, code)
            post { if (sharing === this && open) { state = question; askedAt = SystemClock.elapsedRealtime() } else question.reply.complete(false) }
            val yes = question.await(gone)
            post { if (state === question) state = resting() }
            return yes
        }
        override fun blocked() = tell { if (connected == null) state = LinkState.Blocked }
        override fun connected(computer: PairedDevice) { feed.begin(); call++; tell { desk?.withdraw(); idle.end(); connected = computer; if (state !is LinkState.Asking) state = resting() } }
        override fun left(computer: PairedDevice) = tell { desk?.withdraw(); connected = null; idle.begin(); if (state is LinkState.Connected) state = resting() }

        /** Only asks: whatever comes, the notes change by the person's yes alone. */
        private fun suggested(body: String): SuggestionEnd {
            val desk = desk ?: return SuggestionEnd.Refused
            val suggestion = Suggestion.read(body) ?: return SuggestionEnd.Refused
            val asked = call
            tell { desk.ask(connected?.name ?: return@tell, suggestion) { end -> ends += asked to SuggestionAnswer(suggestion.id, end); server.changed() } }
            return SuggestionEnd.Asked
        }

        override fun news(): ViewReply? {
            while (true) { val (asked, end) = ends.poll() ?: break; if (asked == call) return ViewReply(FeedNews.SUGGESTION, end.json().toByteArray()) }
            // A note too big for the memory of the moment is left out until it changes; the next one follows.
            repeat(MAX_SKIPPED) { try { return feed.next(shared)?.let { ViewReply(it.kind, it.text.toByteArray()) } } catch (error: OutOfMemoryError) { AppAnalytics.recordFailure(error, "computer_link") } }
            return null
        }

        override fun answer(ask: Int, body: ByteArray): ViewReply {
            val now = shared; val what = String(body)
            return try {
                when (ask) {
                    LinkAsk.PAGE -> feed.page(now, what.substringBefore('\n'), what.substringAfter('\n'))?.let { ViewReply(LinkReply.PAGE, it) }
                    LinkAsk.FILE -> feed.file(now, what)?.let(::File)?.takeIf { it.isFile && it.length() <= BackupSizes.MAX_ASSET_BYTES }?.let { file -> ViewReply(LinkReply.FILE, file.length()) { file.inputStream().buffered() } }
                    LinkAsk.BOOK -> feed.book(now, what)?.let { ViewReply(LinkReply.BOOK, it) }
                    LinkAsk.SUGGEST -> ViewReply(LinkReply.SUGGESTED, index = suggested(what).ordinal)
                    // The switch was turned off on the computer. How the question ended is told as always.
                    LinkAsk.WITHDRAW -> { tell { desk?.withdraw(what) }; null }
                    else -> null
                }
            } catch (error: OutOfMemoryError) { AppAnalytics.recordFailure(error, "computer_link"); null } ?: ViewReply(LinkReply.NONE)
        }
        override fun expectFile(about: String, size: Long) = AddedFile.expect(context, about, size)
        override fun takeFile(about: String, file: File) = AddedFile.take(about, file, shared.folders, importNotebook, importBook)
    }

    companion object {
        private const val MAX_SKIPPED = 20
        /** The one that is running, for the reader, which is a screen of its own. */
        var current by mutableStateOf<ComputerLink?>(null); private set
        /** Android 17 asks before an app may use the local network. */
        const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        fun allowed(context: Context) = Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    }
}

/** Belongs on every screen of Folio, over the rest of it: keeps the screen on, and shows the sign. */
@Composable
internal fun ComputerLinkUi(link: ComputerLink, aboveBar: Dp = 0.dp, onOpen: (() -> Unit)? = null) {
    val view = LocalView.current; val browser = BrowserShare.current
    // A sleeping screen would end the sharing. The browser's sign does the same on this view, so this one looks again when that changes.
    DisposableEffect(view, link.running, browser) { val before = view.keepScreenOn; if (link.running) view.keepScreenOn = true; onDispose { view.keepScreenOn = before } }
    if (!link.signInDialog) ComputerLinkSign(link, aboveBar, onOpen)
}

@Composable
internal fun ComputerLink.sign() = (state as? LinkState.Connected)?.let { stringResource(R.string.link_connected, it.computer) } ?: stringResource(R.string.link_waiting)

/** While [link] runs without its screen, a sign that says so, with **Stop**. The browser's own sign goes below it. */
@Composable
internal fun ComputerLinkSign(link: ComputerLink, aboveBar: Dp, onOpen: (() -> Unit)? = null) {
    val browser = BrowserShare.current
    if (link.running && !link.open) SharingSign("computer-link", link.sign(),
        aboveBar + if (browser != null && !browser.open) 64.dp else 0.dp, onOpen, link::stop)
}

/** The screen of [link]: while it is open, Folio on a computer of the same network can connect. */
@Composable
internal fun ComputerLinkScreen(link: ComputerLink, onBack: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(ComputerLink.allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val owner = LocalLifecycleOwner.current
    BackHandler(onBack = onBack)
    DisposableEffect(owner, allowed) {
        // Leaving Folio stopped it.
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_START) { allowed = ComputerLink.allowed(context); link.show() } }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(link) { onDispose(link::hide) }
    LaunchedEffect(link) { while (true) { delay(3000); link.refreshAddress() } }
    ComputerLinkContent(allowed, link.state, link.address, link.computers, link.name, { ask.launch(ComputerLink.PERMISSION) }, link::answer, link::forget, onBack, link::stop.takeIf { link.state is LinkState.Connected }?.let { stop -> { stop(); onBack() } })
}

@Composable
internal fun ComputerLinkContent(allowed: Boolean, state: LinkState, address: String?, computers: List<PairedDevice>, name: String,
                                 onAllow: () -> Unit, onAnswer: (LinkState.Asking, Boolean) -> Unit, onForget: (String) -> Unit, onBack: () -> Unit, onStop: (() -> Unit)? = null) {
    val back = stringResource(R.string.link_back)
    Column(Modifier.fillMaxSize().background(FolioColors.Background).testTag("computer-link")) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.testTag("computer-link-back").semantics { contentDescription = back }) { LucideGlyph(Lucide.ArrowLeft, Modifier, FolioColors.Ink) }
            Text(stringResource(R.string.link_title), Modifier.padding(start = 4.dp), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        HorizontalDivider(color = FolioColors.Hairline)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                Text(stringResource(R.string.link_intro), color = FolioColors.Muted, fontSize = 15.sp, lineHeight = 22.sp)
                Surface(Modifier.padding(top = 20.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, RoundedCornerShape(16.dp), FolioColors.Surface) {
                    val asking = state is LinkState.Asking; val align = if (asking) TextAlign.Center else TextAlign.Start
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = if (asking) Alignment.CenterHorizontally else Alignment.Start) {
                        @Composable fun Heading(text: String) = Text(text, fontSize = if (asking) 22.sp else 17.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, textAlign = align)
                        @Composable fun Body(text: String) = Text(text, Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 21.sp, color = FolioColors.Muted, textAlign = align)
                        when {
                            !allowed -> {
                                Heading(stringResource(R.string.link_permission_title)); Body(stringResource(R.string.link_permission_body))
                                Button(onAllow, Modifier.padding(top = 14.dp).heightIn(min = 48.dp).testTag("computer-link-allow")) { Text(stringResource(R.string.link_allow)) }
                            }
                            state is LinkState.Asking -> {
                                Heading(stringResource(R.string.link_ask_title, state.computer)); Body(stringResource(R.string.link_ask_body))
                                LinkCode(state.code, Modifier.padding(vertical = 20.dp).testTag("computer-link-code"))
                                var ready by remember(state) { mutableStateOf(false) }
                                LaunchedEffect(state) { delay(BrowserShare.READING_MS); ready = true }
                                CodeAnswers("computer-link", ready) { onAnswer(state, it) }
                            }
                            state is LinkState.Blocked -> { Heading(stringResource(R.string.link_blocked_title)); Body(stringResource(R.string.link_blocked_body)) }
                            state is LinkState.Connected -> {
                                Heading(stringResource(R.string.link_connected, state.computer)); Body(stringResource(R.string.link_connected_body))
                                if (onStop != null) Button(onStop, Modifier.padding(top = 14.dp).heightIn(min = 48.dp).testTag("computer-link-end")) { Text(stringResource(R.string.share_stop)) }
                            }
                            state is LinkState.Failed -> { Heading(stringResource(R.string.link_title)); Body(stringResource(R.string.share_failed)) }
                            else -> {
                                Heading(stringResource(R.string.link_waiting))
                                Body(if (address == null) stringResource(R.string.link_no_network) else stringResource(R.string.link_steps, name, address))
                                // Someone who comes from Preferences for the first time may not have the app yet.
                                if (computers.isEmpty()) { Body(stringResource(R.string.share_app_step_get)); LinkSlip(DESKTOP_PAGE, Modifier.padding(top = 8.dp).testTag("computer-link-download")) }
                            }
                        }
                    }
                }
                if (computers.isNotEmpty()) {
                    Text(stringResource(R.string.link_known), Modifier.padding(start = 4.dp, top = 28.dp, bottom = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Muted)
                    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), FolioColors.Surface) { Column {
                        computers.forEach { computer ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(computer.name, Modifier.weight(1f), color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton({ onForget(computer.id) }, Modifier.heightIn(min = 48.dp).testTag("computer-link-forget")) { Text(stringResource(R.string.link_forget), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    } }
                }
            }
        }
    }
}
