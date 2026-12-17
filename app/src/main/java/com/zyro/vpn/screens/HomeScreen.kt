package com.zyro.vpn.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zyro.vpn.MainViewModel
import com.zyro.vpn.components.*
import com.zyro.vpn.vpn.VpnState
import com.zyro.vpn.vpn.VpnStatus
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(vm: MainViewModel, onToggle: () -> Unit) {
    val status by VpnState.status.collectAsState()
    val traffic by VpnState.traffic.collectAsState()
    val ping by VpnState.pingMs.collectAsState()
    val active by VpnState.activeConfig.collectAsState()
    val since by VpnState.connectedAtMs.collectAsState()
    val selId by vm.store.selectedId.collectAsState()
    val cfgs by vm.store.configs.collectAsState()
    val cfg = active ?: cfgs.firstOrNull { it.id == selId }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    val connected = status == VpnStatus.Connected
    val label = when (status) {
        VpnStatus.Connected -> "STOP"; VpnStatus.Connecting -> "…"; else -> "START" }
    val color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.size(200.dp).clip(CircleShape).border(BorderStroke(4.dp, color), CircleShape)
                .clickable(enabled = status != VpnStatus.Connecting) { onToggle() },
            contentAlignment = Alignment.Center,
        ) { Text(label, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = color) }
        Spacer(Modifier.height(12.dp))
        Text(
            when (val s = status) {
                VpnStatus.Connected -> "Connected"; VpnStatus.Connecting -> "Connecting…"
                VpnStatus.Disconnected -> "Disconnected"; is VpnStatus.Error -> "Error"
            }, style = MaterialTheme.typography.titleLarge, color = color)
        (status as? VpnStatus.Error)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(8.dp))
        Section("Server") {
            Row2("Configuration", cfg?.name ?: "None selected")
            Row2("Protocol", cfg?.let { "${it.protocol} · ${it.network}${if (it.reality) " · REALITY" else if (it.tls) " · TLS" else ""}" } ?: "—")
            Row2("Address", cfg?.let { "${it.host}:${it.port}" } ?: "—")
        }
        Section("Statistics") {
            Row2("Duration", if (connected) fmtDuration(now - since) else "00:00:00")
            Row2("Ping", if (connected) ping?.let { "$it ms" } ?: "timeout" else "—")
            if (!traffic.supported) Text("Traffic counters are not supported on this device.", color = MaterialTheme.colorScheme.error)
            else {
                Row2("Upload", "${fmtSpeed(traffic.upSpeed)}  ·  ${fmtBytes(traffic.upTotal)}")
                Row2("Download", "${fmtSpeed(traffic.downSpeed)}  ·  ${fmtBytes(traffic.downTotal)}")
            }
            OutlinedButton(onClick = { vm.resetStats() }) { Text("Reset statistics") }
        }
    }
}
