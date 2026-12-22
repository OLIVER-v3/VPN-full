package com.zyro.vpn.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zyro.vpn.MainViewModel
import com.zyro.vpn.components.Field
import com.zyro.vpn.components.Section
import com.zyro.vpn.components.SwitchRow
import com.zyro.vpn.settings.SettingsStore

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.state.collectAsState()
    var dns by remember(s.dns) { mutableStateOf(s.dns) }
    var mtu by remember(s.mtu) { mutableStateOf(s.mtu.toString()) }
    var http by remember(s.httpPort) { mutableStateOf(s.httpPort.toString()) }
    var socks by remember(s.socksPort) { mutableStateOf(s.socksPort.toString()) }

    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState())) {
        Section("Connection") {
            SwitchRow("Auto connect on app start", s.autoConnect, { v -> vm.update { it.copy(autoConnect = v) } })
            SwitchRow("Reconnect automatically", s.autoReconnect, { v -> vm.update { it.copy(autoReconnect = v) } },
                "Restarts the engine after repeated failed checks (max 5 attempts)")
            SwitchRow("Start VPN on boot", s.startOnBoot, { v -> vm.update { it.copy(startOnBoot = v) } },
                "Works only after VPN permission was granted once. System Always-on VPN is more reliable.")
        }
        Section("DNS & network (applies on next connect)") {
            Field("Remote DNS (e.g. tls://8.8.8.8, https://1.1.1.1/dns-query)", dns, { dns = it })
            Button(onClick = {
                if (SettingsStore.validDns(dns)) vm.update { it.copy(dns = dns.trim()) } else vm.toast("Invalid DNS address")
            }) { Text("Save DNS") }
            SwitchRow("IPv6 support", s.ipv6, { v -> vm.update { it.copy(ipv6 = v) } })
            SwitchRow("Bypass local network (LAN)", s.bypassLan, { v -> vm.update { it.copy(bypassLan = v) } })
            Field("MTU (1280–1500)", mtu, { mtu = it })
            Button(onClick = {
                val m = mtu.toIntOrNull()
                if (m != null && m in 1280..1500) vm.update { it.copy(mtu = m) } else vm.toast("MTU must be 1280–1500")
            }) { Text("Save MTU") }
        }
        Section("Proxy sharing") {
            Field("HTTP port", http, { http = it }); Field("SOCKS5 port", socks, { socks = it })
            Button(onClick = {
                val h = http.toIntOrNull(); val k = socks.toIntOrNull()
                if (h in 1024..65535 && k in 1024..65535 && h != k) vm.update { it.copy(httpPort = h!!, socksPort = k!!) }
                else vm.toast("Ports must be different numbers 1024–65535")
            }) { Text("Save ports") }
            SwitchRow("Require login", s.proxyAuth, { v -> vm.update { it.copy(proxyAuth = v) } },
                "Credentials are generated randomly and stored encrypted")
        }
        Section("Boost") {
            SwitchRow("Boost mode", s.boost, { v -> vm.update { it.copy(boost = v) } },
                "TCP Fast Open + DNS cache. Cuts connection setup time; cannot exceed your ISP speed.")
            SwitchRow("Multiplex (h2mux)", s.multiplex, { v -> vm.update { it.copy(multiplex = v) } },
                "Only if your server supports it, otherwise the connection fails. Not used with XTLS flow.")
        }
        Section("Appearance") {
            SwitchRow("Dark theme", s.darkTheme, { v -> vm.update { it.copy(darkTheme = v) } })
            SwitchRow("Snow animation", s.snow, { v -> vm.update { it.copy(snow = v) } },
                "Turns itself off in battery saver mode")
            SwitchRow("Christmas hat on the power button", s.santa, { v -> vm.update { it.copy(santa = v) } })
        }
        Section("About ZYRO VPN") {
            Text("Version 0.1.0")
            Text("VPN engine: sing-box (libbox)")
            Text("Create by Jerry", style = MaterialTheme.typography.bodySmall)
        }
    }
}
