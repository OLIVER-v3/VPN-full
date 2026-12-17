package com.zyro.vpn.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zyro.vpn.MainViewModel
import com.zyro.vpn.components.Section
import com.zyro.vpn.network.NetworkUtils
import com.zyro.vpn.vpn.HotspotStatus
import com.zyro.vpn.vpn.VpnState
import com.zyro.vpn.vpn.VpnStatus
import com.zyro.vpn.vpn.ZyroVpnService as S

@Composable
fun HotspotScreen(vm: MainViewModel) {
    val st by VpnState.status.collectAsState()
    val proxy by VpnState.proxy.collectAsState()
    val hs by VpnState.hotspot.collectAsState()
    val cap by vm.hotspotCap.collectAsState()
    val s by vm.settings.state.collectAsState()
    var ips by remember { mutableStateOf(NetworkUtils.localIpv4()) }
    LaunchedEffect(Unit) { ips = NetworkUtils.localIpv4(); vm.refreshHotspot() }
    val connected = st == VpnStatus.Connected

    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState())) {
        if (!connected) Text("Connect the VPN first: sharing only works while the tunnel is up.", color = MaterialTheme.colorScheme.error)

        Section("Mode A · Proxy sharing") {
            Text("Other devices set this phone as their proxy. Their traffic leaves through the VPN tunnel.",
                style = MaterialTheme.typography.bodySmall)
            if (ips.isEmpty()) Text("No local network address found (connect to Wi-Fi or turn on the hotspot).")
            ips.forEach { Text("${it.iface}: ${it.ip}") }
            if (!s.proxyAuth) Text("Warning: no password. Anyone on this network can use the proxy.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            else Text("Login: ${s.proxyUser} / ${s.proxyPass}", style = MaterialTheme.typography.bodySmall)
            ProxyRow("HTTP proxy", s.httpPort, proxy.httpPort != null, ips.firstOrNull()?.ip,
                { vm.proxy(S.ACTION_PROXY_START, "http") }, { vm.proxy(S.ACTION_PROXY_STOP, "http") })
            ProxyRow("SOCKS5 proxy", s.socksPort, proxy.socksPort != null, ips.firstOrNull()?.ip,
                { vm.proxy(S.ACTION_PROXY_START, "socks") }, { vm.proxy(S.ACTION_PROXY_STOP, "socks") })
            proxy.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }

        Section("Mode B · Full VPN hotspot (root only)") {
            val c = cap
            when {
                c == null -> Text("Checking device capabilities…")
                !c.supported -> Text("Not available: ${c.reason}")
                else -> Text("Root detected. Hotspot interface ${c.ap}, subnet ${c.subnet}.")
            }
            when (val h = hs) {
                HotspotStatus.Idle -> Text("Status: off")
                is HotspotStatus.RulesApplied -> Text("Status: rules installed on ${h.ap} → ${h.tun}. No client traffic seen yet; this is NOT yet confirmed working.")
                is HotspotStatus.Forwarding -> Text("Status: forwarding confirmed (${h.packets} client packets crossed ${h.ap} → ${h.tun}).")
                is HotspotStatus.Failed -> Text("Failed: ${h.reason}", color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = connected && cap?.supported == true, onClick = { vm.hotspot(S.ACTION_HOTSPOT_APPLY) }) { Text("Start") }
                OutlinedButton(onClick = { vm.hotspot(S.ACTION_HOTSPOT_REMOVE) }) { Text("Stop") }
                TextButton(onClick = { vm.refreshHotspot() }) { Text("Re-check") }
            }
        }
    }
}

@Composable
private fun ProxyRow(label: String, port: Int, running: Boolean, ip: String?, start: () -> Unit, stop: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text("$label · port $port")
            Text(if (running) "Running${ip?.let { " at $it:$port" } ?: ""}" else "Stopped", style = MaterialTheme.typography.bodySmall)
        }
        if (running) OutlinedButton(onClick = stop) { Text("Stop") } else Button(onClick = start) { Text("Start") }
    }
}
