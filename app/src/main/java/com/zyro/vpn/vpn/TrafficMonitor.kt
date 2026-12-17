package com.zyro.vpn.vpn

import android.net.TrafficStats
import android.os.Process
import kotlinx.coroutines.*

/**
 * Real byte counters from the kernel for this app's UID. All tunnel traffic leaves the device through
 * sing-box's sockets (owned by this UID), so this is the on-the-wire (encrypted) volume, slightly above payload.
 */
object TrafficMonitor {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    @Volatile private var baseTx = 0L
    @Volatile private var baseRx = 0L

    fun start() {
        stop()
        val uid = Process.myUid()
        baseTx = TrafficStats.getUidTxBytes(uid); baseRx = TrafficStats.getUidRxBytes(uid)
        if (baseTx == TrafficStats.UNSUPPORTED.toLong() || baseRx == TrafficStats.UNSUPPORTED.toLong()) {
            VpnState.traffic.value = Traffic(supported = false); return
        }
        VpnState.traffic.value = Traffic()
        job = scope.launch {
            var lastTx = baseTx; var lastRx = baseRx
            while (isActive) {
                delay(1000)
                val tx = TrafficStats.getUidTxBytes(uid); val rx = TrafficStats.getUidRxBytes(uid)
                VpnState.traffic.value = Traffic(
                    upSpeed = (tx - lastTx).coerceAtLeast(0), downSpeed = (rx - lastRx).coerceAtLeast(0),
                    upTotal = (tx - baseTx).coerceAtLeast(0), downTotal = (rx - baseRx).coerceAtLeast(0),
                )
                lastTx = tx; lastRx = rx
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        VpnState.traffic.value = VpnState.traffic.value.copy(upSpeed = 0, downSpeed = 0)
    }

    fun reset() {
        val uid = Process.myUid()
        if (job == null) { VpnState.traffic.value = Traffic(); return }
        baseTx = TrafficStats.getUidTxBytes(uid); baseRx = TrafficStats.getUidRxBytes(uid)
        VpnState.traffic.value = VpnState.traffic.value.copy(upTotal = 0, downTotal = 0)
    }
}
