package com.zyro.vpn.vpn

import com.zyro.vpn.config.ProxyConfig
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface VpnStatus {
    data object Disconnected : VpnStatus
    data object Connecting : VpnStatus
    data object Connected : VpnStatus
    data class Error(val message: String) : VpnStatus
}

data class Traffic(
    val upSpeed: Long = 0, val downSpeed: Long = 0,
    val upTotal: Long = 0, val downTotal: Long = 0,
    val supported: Boolean = true,
)

data class ProxyStatus(val httpPort: Int? = null, val socksPort: Int? = null, val error: String? = null)

sealed interface HotspotStatus {
    data object Idle : HotspotStatus
    /** Rules installed, but no client packet has crossed ap -> tun yet. NOT proof of working sharing. */
    data class RulesApplied(val ap: String, val tun: String) : HotspotStatus
    /** Packets from hotspot clients were observed being forwarded into the tunnel. */
    data class Forwarding(val ap: String, val tun: String, val packets: Long) : HotspotStatus
    data class Failed(val reason: String) : HotspotStatus
}

/** Process-wide state written by the service and read by the UI. */
object VpnState {
    val status = MutableStateFlow<VpnStatus>(VpnStatus.Disconnected)
    val activeConfig = MutableStateFlow<ProxyConfig?>(null)
    val connectedAtMs = MutableStateFlow(0L)
    val traffic = MutableStateFlow(Traffic())
    val pingMs = MutableStateFlow<Int?>(null)
    val proxy = MutableStateFlow(ProxyStatus())
    val hotspot = MutableStateFlow<HotspotStatus>(HotspotStatus.Idle)
}
