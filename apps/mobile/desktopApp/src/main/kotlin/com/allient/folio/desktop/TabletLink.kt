package com.allient.folio.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import com.allient.folio.LinkCode
import com.allient.folio.LucideGlyph
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.link_address
import com.allient.folio.desktop.resources.link_agreed
import com.allient.folio.desktop.resources.link_code
import com.allient.folio.desktop.resources.link_connect
import com.allient.folio.desktop.resources.link_same_code
import com.allient.folio.desktop.resources.link_steps
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.desktop.resources.link_unknown
import com.allient.folio.link.LINK_SERVICE
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TabletSmartphone
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.CompletableFuture
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener
import kotlin.concurrent.thread

/** A tablet whose **Show on a computer** screen is open. */
internal data class FoundTablet(val name: String, val host: String, val port: Int)

/** Watches the local network for tablets until closed, on every network this computer is in. */
internal class TabletSearch(onFound: (FoundTablet) -> Unit, onLost: (String) -> Unit) : AutoCloseable {
    private val open = mutableListOf<JmDNS>()
    private var closed = false

    init {
        val listener = object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) = event.dns.requestServiceInfo(event.type, event.name)
            override fun serviceRemoved(event: ServiceEvent) = onLost(event.name)
            override fun serviceResolved(event: ServiceEvent) {
                // Self-assigned 169.254 addresses are announced too and lead nowhere.
                val host = event.info.inet4Addresses.firstOrNull { !it.isLinkLocalAddress }?.hostAddress ?: return
                onFound(FoundTablet(event.name, host, event.info.port))
            }
        }
        thread(isDaemon = true, name = "folio-search") {
            addresses().forEach { address ->
                val dns = runCatching { JmDNS.create(address) }.getOrNull() ?: return@forEach
                val late = synchronized(open) { if (!closed) open += dns; closed }
                if (late) dns.close() else dns.addServiceListener("$LINK_SERVICE.local.", listener)
            }
        }
    }

    private fun addresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isPointToPoint && it.supportsMulticast() }
            .mapNotNull { network -> network.inetAddresses.toList().firstOrNull { it is Inet4Address && !it.isLinkLocalAddress } }
    }.getOrDefault(emptyList())

    override fun close() {
        val all = synchronized(open) { closed = true; open.toList().also { open.clear() } }
        // Closing says goodbye on the network and takes a moment.
        thread(isDaemon = true, name = "folio-search-end") { all.forEach { runCatching { it.close() } } }
    }
}

/** How far reaching a tablet is. */
internal sealed interface Getting {
    data object Choosing : Getting
    data object Calling : Getting
    /** [unknown]: a tablet of this name is paired, but this one does not know this computer. */
    class Comparing(val tablet: String, val code: String, val unknown: Boolean) : Getting {
        val same = CompletableFuture<Boolean>()
        /** Said yes here; the tablet may not have yet. */
        var agreed by mutableStateOf(false)
        private var since = 0L
        fun shown() { since = System.nanoTime() }
        val readable get() = System.nanoTime() - since >= READING_MS * 1_000_000
    }

    companion object { const val READING_MS = 1000L }
}

/** Adds [tablet]. The same device again takes the place of what it announced before; another one with its name stands beside it. */
internal fun List<FoundTablet>.found(tablet: FoundTablet) = filter { it.name != tablet.name || it.host != tablet.host } + tablet

/** "192.168.1.20:43817", as the tablet shows it. */
internal fun tabletAt(address: String): FoundTablet? {
    val (host, port) = Regex("""\s*([A-Za-z0-9.\-]+):(\d{1,5})\s*""").matchEntire(address)?.destructured ?: return null
    return port.toInt().takeIf { it in 1..65535 }?.let { FoundTablet(host, host, it) }
}

@Composable
internal fun TabletDialog(state: Getting, onTablet: (FoundTablet) -> Unit, onSame: (Getting.Comparing) -> Unit, onClose: () -> Unit) {
    var found by remember { mutableStateOf(emptyList<FoundTablet>()) }
    var address by remember { mutableStateOf("") }
    val choosing = state == Getting.Choosing
    if (choosing) DisposableEffect(Unit) {
        val search = TabletSearch({ tablet -> java.awt.EventQueue.invokeLater { found = found.found(tablet) } },
            { name -> java.awt.EventQueue.invokeLater { found = found.filter { it.name != name } } })
        onDispose { search.close(); found = emptyList() }
    }
    var readable by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state) { delay(Getting.READING_MS); readable = true }
    AlertDialog(onClose, {
        if (state is Getting.Comparing && !state.agreed) TextButton({ onSame(state) }, Modifier.testTag("tablet-same-code"), enabled = readable) { Text(stringResource(Res.string.link_same_code)) }
        if (choosing) TextButton({ tabletAt(address)?.let(onTablet) }, Modifier.testTag("tablet-connect"), enabled = tabletAt(address) != null) { Text(stringResource(Res.string.link_connect)) }
    }, Modifier.testTag("tablet-dialog"), dismissButton = { TextButton(onClose, Modifier.testTag("tablet-cancel")) { Text(stringResource(Res.string.cancel)) } },
        title = { if (state is Getting.Comparing) Text(state.tablet, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) else Text(stringResource(Res.string.link_title)) },
        text = { Column(Modifier.fillMaxWidth()) {
            when (state) {
                Getting.Choosing -> {
                    Text(stringResource(Res.string.link_steps))
                    LinearProgressIndicator(Modifier.padding(vertical = 16.dp).fillMaxWidth())
                    found.forEach { tablet ->
                        Row(Modifier.fillMaxWidth().clickable { onTablet(tablet) }.padding(vertical = 12.dp).testTag("tablet-${tablet.name}"), verticalAlignment = Alignment.CenterVertically) {
                            LucideGlyph(Lucide.TabletSmartphone, Modifier.size(20.dp), FolioColors.Sage)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(tablet.name, color = FolioColors.Ink)
                                if (found.count { it.name == tablet.name } > 1) Text("${tablet.host}:${tablet.port}", fontSize = 13.sp, color = FolioColors.Muted)
                            }
                        }
                    }
                    OutlinedTextField(address, { address = it }, Modifier.padding(top = 8.dp).fillMaxWidth().testTag("tablet-address"), singleLine = true,
                        label = { Text(stringResource(Res.string.link_address)) }, placeholder = { Text("192.168.1.20:43817") })
                }
                Getting.Calling -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is Getting.Comparing -> {
                    if (state.unknown) Text(stringResource(Res.string.link_unknown), Modifier.padding(bottom = 12.dp).testTag("tablet-unknown"), color = FolioColors.Danger)
                    Text(stringResource(if (state.agreed) Res.string.link_agreed else Res.string.link_code), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    LinkCode(state.code, Modifier.padding(top = 20.dp).testTag("tablet-code"))
                    if (state.agreed) LinearProgressIndicator(Modifier.padding(top = 16.dp).fillMaxWidth())
                }
            }
        } })
}
