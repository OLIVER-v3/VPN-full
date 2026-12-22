package com.zyro.vpn

import android.Manifest
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.zyro.vpn.screens.*
import com.zyro.vpn.components.SnowBackground
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.zyro.vpn.ui.ZyroTheme
import com.zyro.vpn.vpn.VpnState
import com.zyro.vpn.vpn.VpnStatus

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Auto connect: only when permission is already granted (a dialog cannot be skipped).
        if (savedInstanceState == null && vm.settings.state.value.autoConnect && vm.selected() != null &&
            VpnState.status.value == VpnStatus.Disconnected && VpnService.prepare(this) == null) vm.startVpn()
        setContent {
            val s by vm.settings.state.collectAsState()
            ZyroTheme(s.darkTheme) { ZyroApp(vm) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZyroApp(vm: MainViewModel) {
    val ctx = LocalContext.current
    val status by VpnState.status.collectAsState()
    val msg by vm.message.collectAsState()
    val snack = remember { SnackbarHostState() }
    var tab by remember { mutableIntStateOf(0) }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }

    val vpnPerm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) vm.startVpn() else vm.toast("VPN permission denied")
    }
    fun toggle() {
        if (status == VpnStatus.Connected) { vm.stopVpn(); return }
        if (vm.selected() == null) { vm.toast("Select or import a configuration first"); tab = 1; return }
        val i = VpnService.prepare(ctx)
        if (i != null) vpnPerm.launch(i) else vm.startVpn()
    }

    val tabs = listOf("Home", "Configs", "Share", "Settings")
    val icons = listOf(R.drawable.ic_home, R.drawable.ic_list, R.drawable.ic_share, R.drawable.ic_settings)
    val st by vm.settings.state.collectAsState()
    val powerSave = remember { ctx.getSystemService(PowerManager::class.java).isPowerSaveMode }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    if (st.snow && !powerSave) SnowBackground(if (st.darkTheme) Color.White else Color(0xFF7FA8D8))
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(painterResource(icons[i]), contentDescription = t) }, label = { Text(t) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen(vm, ::toggle)
                1 -> ConfigsScreen(vm)
                2 -> HotspotScreen(vm)
                else -> SettingsScreen(vm)
            }
        }
    }
    }
}
