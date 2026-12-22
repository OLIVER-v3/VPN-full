package com.zyro.vpn.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.zyro.vpn.MainViewModel
import com.zyro.vpn.R
import com.zyro.vpn.components.*
import com.zyro.vpn.vpn.VpnState
import com.zyro.vpn.vpn.VpnStatus
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(vm: MainViewModel, onToggle: () -> Unit) {
    val status by VpnState.status.collectAsState()
    val active by VpnState.activeConfig.collectAsState()
    val selId by vm.store.selectedId.collectAsState()
    val cfgs by vm.store.configs.collectAsState()
    val cfg = active ?: cfgs.firstOrNull { it.id == selId }
    val connected = status == VpnStatus.Connected
    val color by animateColorAsState(
        if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, label = "ring")

    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(30.dp))
        PowerButton(status, color, vm.settings.state.collectAsState().value.santa, onToggle)
        Spacer(Modifier.height(12.dp))
        Text(
            when (status) {
                VpnStatus.Connected -> "Connected"; VpnStatus.Connecting -> "Connecting…"
                VpnStatus.Disconnected -> "Disconnected"; is VpnStatus.Error -> "Error"
            }, style = MaterialTheme.typography.titleLarge, color = color)
        (status as? VpnStatus.Error)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(8.dp))
        Section("Server") {
            Row2("Configuration", (cfg?.country?.let { flagEmoji(it) + " " } ?: "") + (cfg?.name ?: "None selected"))
            Row2("Protocol", cfg?.let { "${it.protocol} · ${it.network}${if (it.reality) " · REALITY" else if (it.tls) " · TLS" else ""}" } ?: "—")
            Row2("Address", cfg?.let { "${it.host}:${it.port}" } ?: "—")
        }
        Stats(vm, connected)
    }
}

@Composable
private fun PowerButton(status: VpnStatus, color: androidx.compose.ui.graphics.Color, santa: Boolean, onToggle: () -> Unit) {
    val connecting = status == VpnStatus.Connecting
    // The pulse runs only while connecting, so an idle screen does no animation work.
    val pulse = if (connecting) rememberInfiniteTransition(label = "pulse")
        .animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a").value else 1f
    Box(Modifier.size(190.dp)) {
        Box(
            Modifier.fillMaxSize().clip(CircleShape).border(BorderStroke(4.dp, color), CircleShape)
                .clickable(enabled = !connecting) { onToggle() }.alpha(pulse),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_power), contentDescription = "Power", tint = color, modifier = Modifier.size(84.dp))
        }
        if (santa) Image(
            painterResource(R.drawable.ic_santa_hat), contentDescription = null,
            modifier = Modifier.size(92.dp).align(Alignment.TopStart).offset(x = 6.dp, y = (-34).dp).rotate(-18f),
        )
    }
}

/** Isolated so the 1 s ticks only recompose this small subtree. */
@Composable
private fun Stats(vm: MainViewModel, connected: Boolean) {
    val traffic by VpnState.traffic.collectAsState()
    val ping by VpnState.pingMs.collectAsState()
    val since by VpnState.connectedAtMs.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connected) { while (connected) { now = System.currentTimeMillis(); delay(1000) } }

    Section("Statistics") {
        Row2("Duration", if (connected) fmtDuration(now - since) else "00:00:00")
        Row2("Ping", if (connected) ping?.let { "$it ms" } ?: "timeout" else "—")
        if (!traffic.supported) Text("Traffic counters are not supported on this device.", color = MaterialTheme.colorScheme.error)
        else {
            SpeedRow(R.drawable.ic_arrow_up, "Upload", fmtSpeed(traffic.upSpeed), fmtBytes(traffic.upTotal))
            SpeedRow(R.drawable.ic_arrow_down, "Download", fmtSpeed(traffic.downSpeed), fmtBytes(traffic.downTotal))
        }
        OutlinedButton(onClick = { vm.resetStats() }) { Text("Reset statistics") }
    }
}

@Composable
private fun SpeedRow(icon: Int, label: String, speed: String, total: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text("$speed  ·  $total")
    }
}
