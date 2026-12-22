package com.zyro.vpn.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.zyro.vpn.MainViewModel
import com.zyro.vpn.R
import com.zyro.vpn.components.Field
import com.zyro.vpn.components.IconTextAction
import com.zyro.vpn.components.IconTextButton
import com.zyro.vpn.components.flagEmoji
import com.zyro.vpn.config.Protocol
import com.zyro.vpn.config.ProxyConfig

@Composable
fun ConfigsScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val list by vm.store.configs.collectAsState()
    val sel by vm.store.selectedId.collectAsState()
    val lat by vm.latency.collectAsState()
    var urlDialog by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<ProxyConfig?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf<ProxyConfig?>(null) }
    var confirmDelete by remember { mutableStateOf<ProxyConfig?>(null) }

    // Find the country (flag) of servers that don't have one yet.
    LaunchedEffect(list.size) { vm.detectCountries() }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> u?.let(vm::importFile) }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconTextButton(R.drawable.ic_clipboard, "Clipboard") {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                if (t.isNullOrBlank()) vm.toast("Clipboard is empty") else vm.importText(t)
            }
            IconTextButton(R.drawable.ic_qr, "QR") {
                GmsBarcodeScanning.getClient(ctx).startScan()
                    .addOnSuccessListener { b -> b.rawValue?.let(vm::importText) ?: vm.toast("Empty QR code") }
                    .addOnFailureListener { vm.toast("QR scan failed: ${it.message}") }
            }
            IconTextButton(R.drawable.ic_link, "URL") { urlDialog = true }
            IconTextButton(R.drawable.ic_file, "File") { filePicker.launch("*/*") }
            IconTextButton(R.drawable.ic_add, "Add") { form = null; showForm = true }
        }
        Spacer(Modifier.height(8.dp))
        if (list.isEmpty()) Text("No configurations yet. Import one or add it manually.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { c ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = c.id == sel, onClick = { vm.select(c.id) })
                            Column(Modifier.weight(1f)) {
                                Text((c.country?.let { flagEmoji(it) } ?: "\uD83C\uDF10") + " " + c.name, style = MaterialTheme.typography.titleSmall)
                                Text("${c.protocol} · ${c.network}${if (c.reality) " · REALITY" else if (c.tls) " · TLS" else ""} · ${c.host}:${c.port}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (lat.containsKey(c.id)) Text(lat[c.id]?.let { "$it ms" } ?: "unreachable", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            IconTextAction(R.drawable.ic_speed, "Test") { vm.test(c) }
                            IconTextAction(R.drawable.ic_edit, "Edit") { form = c; showForm = true }
                            IconTextAction(R.drawable.ic_share, "Export") { export = c }
                            IconTextAction(R.drawable.ic_delete, "Delete") { confirmDelete = c }
                        }
                    }
                }
            }
        }
    }

    if (urlDialog) {
        var u by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { urlDialog = false }, title = { Text("Import from URL") },
            text = { Field("Subscription / config URL", u, { u = it }) },
            confirmButton = { TextButton(onClick = { vm.importUrl(u); urlDialog = false }) { Text("Import") } },
            dismissButton = { TextButton(onClick = { urlDialog = false }) { Text("Cancel") } })
    }
    export?.let { c ->
        val uri = vm.exportUri(c)
        AlertDialog(onDismissRequest = { export = null }, title = { Text("Export ${c.name}") },
            text = { Text(uri, maxLines = 6, style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                TextButton(onClick = {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, uri), "Share configuration"))
                    export = null
                }) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("config", uri))
                    vm.toast("Copied"); export = null
                }) { Text("Copy") }
            })
    }
    confirmDelete?.let { c ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text("Delete ${c.name}?") },
            confirmButton = { TextButton(onClick = { vm.delete(c.id); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } })
    }
    if (showForm) ConfigForm(initial = form, onDismiss = { showForm = false }, onSave = { vm.save(it) ?: run { showForm = false; null } })
}

@Composable
private fun ConfigForm(initial: ProxyConfig?, onDismiss: () -> Unit, onSave: (ProxyConfig) -> String?) {
    var proto by remember { mutableStateOf(initial?.protocol ?: Protocol.VLESS) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf(initial?.port?.toString() ?: "443") }
    var uuid by remember { mutableStateOf(initial?.uuid ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var method by remember { mutableStateOf(initial?.method ?: "aes-256-gcm") }
    var network by remember { mutableStateOf(initial?.network ?: "tcp") }
    var security by remember { mutableStateOf(if (initial?.reality == true) "reality" else if (initial?.tls == true) "tls" else "none") }
    var sni by remember { mutableStateOf(initial?.sni ?: "") }
    var path by remember { mutableStateOf(initial?.path ?: "") }
    var hostHeader by remember { mutableStateOf(initial?.hostHeader ?: "") }
    var service by remember { mutableStateOf(initial?.serviceName ?: "") }
    var flow by remember { mutableStateOf(initial?.flow ?: "") }
    var pbk by remember { mutableStateOf(initial?.realityPublicKey ?: "") }
    var sid by remember { mutableStateOf(initial?.realityShortId ?: "") }
    var fp by remember { mutableStateOf(initial?.fingerprint ?: "") }
    var aid by remember { mutableStateOf(initial?.alterId?.toString() ?: "0") }
    var error by remember { mutableStateOf<String?>(null) }
    val v = proto == Protocol.VLESS || proto == Protocol.VMESS
    val transport = v || proto == Protocol.TROJAN
    val hasPassword = proto == Protocol.TROJAN || proto == Protocol.SHADOWSOCKS || proto == Protocol.SOCKS || proto == Protocol.HTTP

    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (initial == null) "Add configuration" else "Edit configuration") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Horizontal scroll: a vertical scroll nested in this vertical scroll would crash.
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Protocol.entries.forEach { FilterChip(selected = proto == it, onClick = { proto = it }, label = { Text(it.name) }) }
                }
                Field("Name", name, { name = it }); Field("Server", host, { host = it }); Field("Port", port, { port = it })
                if (v) Field("UUID", uuid, { uuid = it })
                if (proto == Protocol.VMESS) Field("Alter ID", aid, { aid = it })
                if (hasPassword) Field("Password", password, { password = it })
                if (proto == Protocol.SOCKS || proto == Protocol.HTTP) Field("Username (optional)", username, { username = it })
                if (proto == Protocol.SHADOWSOCKS) Field("Method", method, { method = it })
                if (transport) {
                    Text("Transport")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("tcp", "ws", "grpc", "httpupgrade").forEach { FilterChip(selected = network == it, onClick = { network = it }, label = { Text(it) }) }
                    }
                    if (network == "ws" || network == "httpupgrade") { Field("Path", path, { path = it }); Field("Host header", hostHeader, { hostHeader = it }) }
                    if (network == "grpc") Field("Service name", service, { service = it })
                    if (proto != Protocol.TROJAN) {
                        Text("Security")
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("none", "tls", "reality").forEach { FilterChip(selected = security == it, onClick = { security = it }, label = { Text(it) }) }
                        }
                    }
                    if (proto == Protocol.TROJAN || security != "none") { Field("SNI", sni, { sni = it }); Field("Fingerprint (e.g. chrome)", fp, { fp = it }) }
                    if (proto == Protocol.VLESS) Field("Flow (e.g. xtls-rprx-vision)", flow, { flow = it })
                    if (security == "reality" && proto != Protocol.TROJAN) { Field("REALITY public key", pbk, { pbk = it }); Field("REALITY short id", sid, { sid = it }) }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val p = port.toIntOrNull()
                if (p == null) { error = "Port must be a number"; return@TextButton }
                fun n(s: String) = s.trim().ifEmpty { null }
                val h = host.trim()
                // Edit keeps every field the form doesn't show (ALPN, insecure flag, ...) by copying the original.
                val base = initial ?: ProxyConfig(name = "", protocol = proto, host = h, port = p)
                val reality = transport && proto != Protocol.TROJAN && security == "reality"
                val c = base.copy(
                    name = name.ifBlank { h }, protocol = proto, host = h, port = p,
                    uuid = if (v) n(uuid) else null, alterId = aid.toIntOrNull() ?: 0,
                    security = if (proto == Protocol.VMESS) "auto" else null,
                    password = if (hasPassword) password.ifEmpty { null } else null,
                    username = if (proto == Protocol.SOCKS || proto == Protocol.HTTP) n(username) else null,
                    method = if (proto == Protocol.SHADOWSOCKS) n(method) else null,
                    network = if (transport) network else "tcp",
                    tls = proto == Protocol.TROJAN || (transport && security != "none"), reality = reality,
                    sni = n(sni), path = n(path), hostHeader = n(hostHeader), serviceName = n(service),
                    flow = if (proto == Protocol.VLESS) n(flow) else null, fingerprint = n(fp),
                    realityPublicKey = if (reality) n(pbk) else null, realityShortId = if (reality) n(sid) else null,
                    country = if (initial != null && initial.host == h) initial.country else null,
                )
                error = onSave(c)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
