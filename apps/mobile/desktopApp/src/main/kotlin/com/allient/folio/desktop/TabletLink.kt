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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import com.allient.folio.LucideGlyph
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.link_address
import com.allient.folio.desktop.resources.link_code
import com.allient.folio.desktop.resources.link_connect
import com.allient.folio.desktop.resources.link_getting
import com.allient.folio.desktop.resources.link_steps
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.link.LINK_SERVICE
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TabletSmartphone
import org.jetbrains.compose.resources.stringResource
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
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

/** How far getting the notes from a tablet is. */
internal sealed interface Getting {
    data object Choosing : Getting
    data object Calling : Getting
    data class Comparing(val tablet: String, val code: String) : Getting
    data class Receiving(val fraction: Float) : Getting
}

/** "192.168.1.20:43817", as the tablet shows it. */
internal fun tabletAt(address: String): FoundTablet? {
    val (host, port) = Regex("""\s*([A-Za-z0-9.\-]+):(\d{1,5})\s*""").matchEntire(address)?.destructured ?: return null
    return port.toInt().takeIf { it in 1..65535 }?.let { FoundTablet(host, host, it) }
}

@Composable
internal fun TabletDialog(state: Getting, onTablet: (FoundTablet) -> Unit, onClose: () -> Unit) {
    val found = remember { mutableStateListOf<FoundTablet>() }
    var address by remember { mutableStateOf("") }
    val choosing = state == Getting.Choosing
    if (choosing) DisposableEffect(Unit) {
        val search = TabletSearch({ tablet -> java.awt.EventQueue.invokeLater { found.removeAll { it.name == tablet.name }; found += tablet } },
            { name -> java.awt.EventQueue.invokeLater { found.removeAll { it.name == name } } })
        onDispose { search.close(); found.clear() }
    }
    AlertDialog(onClose, {
        if (choosing) TextButton({ tabletAt(address)?.let(onTablet) }, Modifier.testTag("tablet-connect"), enabled = tabletAt(address) != null) { Text(stringResource(Res.string.link_connect)) }
    }, Modifier.testTag("tablet-dialog"), dismissButton = { TextButton(onClose, Modifier.testTag("tablet-cancel")) { Text(stringResource(Res.string.cancel)) } },
        title = { Text(if (state is Getting.Comparing) state.tablet else stringResource(Res.string.link_title)) },
        text = { Column(Modifier.fillMaxWidth()) {
            when (state) {
                Getting.Choosing -> {
                    Text(stringResource(Res.string.link_steps))
                    LinearProgressIndicator(Modifier.padding(vertical = 16.dp).fillMaxWidth())
                    found.forEach { tablet ->
                        Row(Modifier.fillMaxWidth().clickable { onTablet(tablet) }.padding(vertical = 12.dp).testTag("tablet-${tablet.name}"), verticalAlignment = Alignment.CenterVertically) {
                            LucideGlyph(Lucide.TabletSmartphone, Modifier.size(20.dp), FolioColors.Sage)
                            Text(tablet.name, Modifier.padding(start = 12.dp), color = FolioColors.Ink)
                        }
                    }
                    OutlinedTextField(address, { address = it }, Modifier.padding(top = 8.dp).fillMaxWidth().testTag("tablet-address"), singleLine = true,
                        label = { Text(stringResource(Res.string.link_address)) }, placeholder = { Text("192.168.1.20:43817") })
                }
                Getting.Calling -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is Getting.Comparing -> {
                    Text(stringResource(Res.string.link_code))
                    Text(state.code.chunked(3).joinToString(" "), Modifier.padding(top = 16.dp).testTag("tablet-code"), fontSize = 40.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, letterSpacing = 2.sp)
                }
                is Getting.Receiving -> {
                    Text(stringResource(Res.string.link_getting))
                    if (state.fraction > 0f) LinearProgressIndicator({ state.fraction }, Modifier.padding(top = 16.dp).fillMaxWidth()) else LinearProgressIndicator(Modifier.padding(top = 16.dp).fillMaxWidth())
                }
            }
        } })
}
