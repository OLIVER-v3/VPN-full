package com.zyro.vpn

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zyro.vpn.config.*
import com.zyro.vpn.hotspot.HotspotCapability
import com.zyro.vpn.hotspot.HotspotForwarder
import com.zyro.vpn.network.GeoLookup
import com.zyro.vpn.network.NetworkUtils
import com.zyro.vpn.settings.Settings
import com.zyro.vpn.settings.SettingsStore
import com.zyro.vpn.vpn.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    val store = ConfigStore.get(app)
    val settings = SettingsStore.get(app)
    val message = MutableStateFlow<String?>(null)
    val latency = MutableStateFlow<Map<String, Int?>>(emptyMap())
    val hotspotCap = MutableStateFlow<HotspotCapability?>(null)

    fun toast(m: String) { message.value = m }

    // ---- connection ----
    fun selected() = store.selected()
    fun startVpn() = ZyroVpnService.start(app)
    fun stopVpn() = ZyroVpnService.send(app, ZyroVpnService.ACTION_STOP)
    fun resetStats() = TrafficMonitor.reset()

    // ---- import / export ----
    private fun handle(r: ImportResult) {
        if (r.added.isNotEmpty()) { store.addAll(r.added); detectCountries() }
        message.value = when {
            r.added.isEmpty() && r.errors.isNotEmpty() -> "Import failed: ${r.errors.first()}"
            r.errors.isNotEmpty() -> "Imported ${r.added.size}, skipped ${r.errors.size}: ${r.errors.first()}"
            r.added.isEmpty() -> "No configuration found"
            else -> "Imported ${r.added.size} configuration(s)"
        }
    }
    private fun guarded(block: () -> ImportResult) = viewModelScope.launch(Dispatchers.IO) {
        try { handle(block()) } catch (e: ConfigException) { message.value = e.message } catch (e: Exception) { message.value = "Import failed: ${e.message}" }
    }
    fun importText(t: String) { guarded { ConfigImporter.fromText(t) } }
    fun importUrl(u: String) { guarded { ConfigImporter.fromUrl(u) } }
    fun importFile(uri: Uri) { guarded { ConfigImporter.fromFile(app, uri) } }

    fun save(c: ProxyConfig): String? = try { ConfigParser.validate(c); store.upsert(c); null } catch (e: ConfigException) { e.message }
    fun delete(id: String) = store.delete(id)
    fun select(id: String) {
        store.select(id)
        if (VpnState.status.value == VpnStatus.Connected) message.value = "Reconnect to use the new configuration"
    }
    fun exportUri(c: ProxyConfig) = ConfigExporter.toUri(c)

    fun test(c: ProxyConfig) = viewModelScope.launch(Dispatchers.IO) {
        val ms = NetworkUtils.tcpPing(app, c.host, c.port)
        latency.value = latency.value + (c.id to ms)
        if (ms == null) message.value = "${c.name}: server unreachable"
    }

    private var detecting = false
    /** Looks up the country of servers that have none yet (sends only server IPs to ipwho.is). */
    fun detectCountries() {
        if (detecting) return
        detecting = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                for (c in store.configs.value.filter { it.country == null }) {
                    val cc = GeoLookup.countryCode(c.host) ?: continue
                    store.get(c.id)?.let { store.upsert(it.copy(country = cc)) }
                }
            } finally { detecting = false }
        }
    }

    // ---- settings ----
    fun update(f: (Settings) -> Settings) = settings.update(f)

    // ---- proxy sharing / hotspot ----
    fun proxy(action: String, kind: String) {
        if (VpnState.status.value != VpnStatus.Connected && action == ZyroVpnService.ACTION_PROXY_START) {
            message.value = "Connect the VPN first"; return
        }
        ZyroVpnService.send(app, action, kind)
    }

    fun refreshHotspot() = viewModelScope.launch(Dispatchers.IO) { hotspotCap.value = HotspotForwarder.detect() }
    fun hotspot(action: String) = ZyroVpnService.send(app, action)
}
