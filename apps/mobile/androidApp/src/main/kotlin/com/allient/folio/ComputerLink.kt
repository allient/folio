package com.allient.folio

import android.Manifest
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.allient.folio.link.LINK_SERVICE
import com.allient.folio.link.LinkServer
import com.allient.folio.link.PairedDevice
import com.allient.folio.link.TabletSide
import com.allient.folio.link.hex
import com.allient.folio.link.unhex
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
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
    data class Sending(val computer: String, val fraction: Float) : LinkState
    data class Sent(val computer: String) : LinkState
    data object Failed : LinkState
    data object Blocked : LinkState
}

/** Shares the library with computers on the same network between [start] and [stop], never otherwise. */
internal class ComputerLink(private val context: Context, private val post: (() -> Unit) -> Unit, private val pack: () -> File) : TabletSide {
    var state by mutableStateOf<LinkState>(LinkState.Waiting); private set
    var address by mutableStateOf<String?>(null); private set
    var computers by mutableStateOf<List<PairedDevice>>(emptyList()); private set
    private val paired = PairedComputers(context)
    private var server: LinkServer? = null
    private var announced: NsdManager.RegistrationListener? = null

    override val name: String = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    fun start() {
        if (server != null) return
        computers = paired.all(); state = LinkState.Waiting
        val next = try { LinkServer(this) } catch (_: java.io.IOException) { state = LinkState.Failed; return }
        next.start(); server = next
        refreshAddress()
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            // The address on the screen still works.
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        val info = NsdServiceInfo().apply { serviceName = name; serviceType = LINK_SERVICE; port = next.port }
        runCatching { context.getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onSuccess { announced = listener }
    }

    /** The device may join another network while the screen is open. */
    fun refreshAddress() { address = server?.let { server -> localAddress()?.let { "$it:${server.port}" } } }

    fun stop() {
        announced?.let { runCatching { context.getSystemService(NsdManager::class.java).unregisterService(it) } }
        announced = null
        server?.close(); server = null
    }

    /** The person's answer to [LinkState.Asking]. */
    fun answer(question: LinkState.Asking, yes: Boolean) { question.reply.complete(yes); if (state == question) state = LinkState.Waiting }
    fun forget(id: String) { paired.forget(id); computers = paired.all() }

    // From here on the server's thread calls.
    override fun paired() = paired.all()
    override fun remember(device: PairedDevice) { paired.add(device); post { computers = paired.all() } }
    override fun approve(name: String, code: String, gone: () -> Boolean): Boolean {
        val question = LinkState.Asking(name, code)
        post { state = question }
        val until = SystemClock.elapsedRealtime() + 120_000
        while (!question.reply.isDone && !gone() && SystemClock.elapsedRealtime() < until) {
            try { question.reply.get(200, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) { }
        }
        val yes = question.reply.getNow(false)
        if (!yes) post { if (state == question) state = LinkState.Waiting }
        return yes
    }
    override fun blocked() = post { state = LinkState.Blocked }
    override fun library() = pack()
    override fun sending(name: String, fraction: Float) = post { state = LinkState.Sending(name, fraction) }
    override fun sent(name: String) = post { state = LinkState.Sent(name) }
    override fun failed(error: Exception) = post { state = LinkState.Failed }

    private fun localAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .sortedByDescending { it.name.startsWith("wlan") || it.name.startsWith("eth") }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    companion object {
        /** Android 17 asks before an app may use the local network. */
        const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        fun allowed(context: Context) = Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    }
}

/** **Show on a computer**: while it is open, Folio on a computer of the same network can get the notes. */
@Composable
internal fun ComputerLinkScreen(pack: () -> File, onBack: () -> Unit) {
    val context = LocalContext.current; val view = LocalView.current
    val latestPack by rememberUpdatedState(pack)
    val link = remember { ComputerLink(context.applicationContext, { view.post(it) }) { latestPack() } }
    var allowed by remember { mutableStateOf(ComputerLink.allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val owner = LocalLifecycleOwner.current
    BackHandler(onBack = onBack)
    DisposableEffect(owner, allowed) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) { if (allowed) link.start() else allowed = ComputerLink.allowed(context) }
            if (event == Lifecycle.Event.ON_STOP) link.stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); link.stop() }
    }
    LaunchedEffect(link) { while (true) { delay(3000); link.refreshAddress() } }
    // A sleeping screen would stop the sharing in the middle.
    DisposableEffect(view) { val before = view.keepScreenOn; view.keepScreenOn = true; onDispose { view.keepScreenOn = before } }
    ComputerLinkContent(allowed, link.state, link.address, link.computers, link.name, { ask.launch(ComputerLink.PERMISSION) }, link::answer, link::forget, onBack)
}

@Composable
internal fun ComputerLinkContent(allowed: Boolean, state: LinkState, address: String?, computers: List<PairedDevice>, name: String,
                                 onAllow: () -> Unit, onAnswer: (LinkState.Asking, Boolean) -> Unit, onForget: (String) -> Unit, onBack: () -> Unit) {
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
                    Column(Modifier.padding(20.dp)) {
                        @Composable fun Heading(text: String) = Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
                        @Composable fun Body(text: String) = Text(text, Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 21.sp, color = FolioColors.Muted)
                        when {
                            !allowed -> {
                                Heading(stringResource(R.string.link_permission_title)); Body(stringResource(R.string.link_permission_body))
                                Button(onAllow, Modifier.padding(top = 14.dp).heightIn(min = 48.dp).testTag("computer-link-allow")) { Text(stringResource(R.string.link_allow)) }
                            }
                            state is LinkState.Asking -> {
                                Heading(stringResource(R.string.link_ask_title, state.computer)); Body(stringResource(R.string.link_ask_body))
                                // Spaced for the eye, read digit by digit by TalkBack.
                                Text(state.code.chunked(3).joinToString(" "), Modifier.padding(vertical = 14.dp).testTag("computer-link-code").semantics { contentDescription = state.code.toList().joinToString(" ") },
                                    fontSize = 40.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, letterSpacing = 2.sp)
                                Row {
                                    Button({ onAnswer(state, true) }, Modifier.heightIn(min = 48.dp).testTag("computer-link-yes")) { Text(stringResource(R.string.link_yes)) }
                                    TextButton({ onAnswer(state, false) }, Modifier.padding(start = 8.dp).heightIn(min = 48.dp).testTag("computer-link-no")) { Text(stringResource(R.string.link_no)) }
                                }
                            }
                            state is LinkState.Blocked -> { Heading(stringResource(R.string.link_blocked_title)); Body(stringResource(R.string.link_blocked_body)) }
                            state is LinkState.Sending -> {
                                Heading(stringResource(R.string.link_sending, state.computer))
                                if (state.fraction > 0f) LinearProgressIndicator({ state.fraction }, Modifier.padding(top = 14.dp).fillMaxWidth()) else LinearProgressIndicator(Modifier.padding(top = 14.dp).fillMaxWidth())
                            }
                            else -> {
                                Heading(when (state) { is LinkState.Sent -> stringResource(R.string.link_sent, state.computer); LinkState.Failed -> stringResource(R.string.link_failed); else -> stringResource(R.string.link_waiting) })
                                Body(if (address == null) stringResource(R.string.link_no_network) else stringResource(R.string.link_steps, name, address))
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
