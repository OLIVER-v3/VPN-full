package com.zyro.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.zyro.vpn.MainActivity
import com.zyro.vpn.R
import com.zyro.vpn.components.fmtSpeed
import com.zyro.vpn.components.flagEmoji
import com.zyro.vpn.config.ConfigStore
import com.zyro.vpn.config.ProxyConfig
import com.zyro.vpn.network.GeoLookup
import com.zyro.vpn.engine.BoxPlatform
import com.zyro.vpn.engine.BuildOptions
import com.zyro.vpn.engine.SingboxConfigBuilder
import com.zyro.vpn.hotspot.HotspotForwarder
import com.zyro.vpn.hotspot.ProxyServer
import com.zyro.vpn.network.NetworkUtils
import com.zyro.vpn.settings.SettingsStore
import io.nekohasekai.libbox.BoxService
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ZyroVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.zyro.vpn.START"
        const val ACTION_STOP = "com.zyro.vpn.STOP"
        const val ACTION_PROXY_START = "com.zyro.vpn.PROXY_START"
        const val ACTION_PROXY_STOP = "com.zyro.vpn.PROXY_STOP"
        const val ACTION_HOTSPOT_APPLY = "com.zyro.vpn.HOTSPOT_APPLY"
        const val ACTION_HOTSPOT_REMOVE = "com.zyro.vpn.HOTSPOT_REMOVE"
        const val EXTRA_KIND = "kind"
        private const val CHANNEL = "zyro_vpn"
        private const val NOTIF_ID = 1
        private const val MAX_RECONNECTS = 5
        @Volatile private var setupDone = false

        fun start(ctx: Context) = ContextCompat.startForegroundService(
            ctx, Intent(ctx, ZyroVpnService::class.java).setAction(ACTION_START))

        fun send(ctx: Context, action: String, kind: String? = null) {
            ctx.startService(Intent(ctx, ZyroVpnService::class.java).setAction(action).putExtra(EXTRA_KIND, kind))
        }

        fun wantConnected(ctx: Context) = ctx.getSharedPreferences("zyro_state", MODE_PRIVATE).getBoolean("want", false)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var box: BoxService? = null
    private var platform: BoxPlatform? = null
    private var healthJob: Job? = null
    private var hotspotJob: Job? = null
    private var notifJob: Job? = null
    private var reconnects = 0
    private val proxy = ProxyServer()
    private lateinit var settings: SettingsStore

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore.get(this)
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "VPN status", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { foreground("Disconnecting…"); scope.launch { disconnect(userInitiated = true) } }
            ACTION_PROXY_START -> scope.launch { startProxy(intent.getStringExtra(EXTRA_KIND)) }
            ACTION_PROXY_STOP -> scope.launch { stopProxy(intent.getStringExtra(EXTRA_KIND)) }
            ACTION_HOTSPOT_APPLY -> scope.launch { applyHotspot() }
            ACTION_HOTSPOT_REMOVE -> scope.launch { removeHotspot() }
            else -> {
                // ACTION_START, or null intent when the system restarts the service after killing it
                if (intent == null && !(settings.state.value.autoReconnect && wantConnected(this))) {
                    stopSelf(); return START_NOT_STICKY
                }
                foreground("Connecting…")
                scope.launch { connect() }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() { scope.launch { disconnect(userInitiated = true) } }

    override fun onDestroy() {
        runBlocking { lock.withLock { teardown() } }
        scope.cancel()
        super.onDestroy()
    }

    // ---- connection lifecycle -------------------------------------------------------------

    private suspend fun connect() = lock.withLock { connectLocked() }

    private suspend fun connectLocked() {
        VpnState.status.value = VpnStatus.Connecting
        try {
            val cfg = ConfigStore.get(this).selected() ?: error("No configuration selected")
            val s = settings.state.value
            val json = SingboxConfigBuilder.build(cfg, BuildOptions(s.dns, s.ipv6, s.mtu, s.bypassLan, s.boost, s.multiplex))
            ensureSetup()
            Libbox.checkConfig(json) // engine-side validation; throws with a readable message
            val p = BoxPlatform(this) { Builder() }
            val b = Libbox.newService(json, p)
            b.start()
            platform = p; box = b
            VpnState.activeConfig.value = cfg
            VpnState.connectedAtMs.value = System.currentTimeMillis()
            VpnState.status.value = VpnStatus.Connected
            getSharedPreferences("zyro_state", MODE_PRIVATE).edit().putBoolean("want", true).apply()
            TrafficMonitor.start()
            foreground("Connected", cfg.name)
            startHealthCheck()
            startNotifUpdates()
            lookupCountry(cfg)
        } catch (e: Throwable) {
            teardown()
            VpnState.status.value = VpnStatus.Error(e.message ?: e.javaClass.simpleName)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun reconnect() = lock.withLock {
        foreground("Reconnecting…")
        teardown(keepProxyServers = false)
        connectLocked()
    }

    private suspend fun disconnect(userInitiated: Boolean) = lock.withLock {
        teardown()
        if (userInitiated) getSharedPreferences("zyro_state", MODE_PRIVATE).edit().putBoolean("want", false).apply()
        VpnState.status.value = VpnStatus.Disconnected
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun teardown(keepProxyServers: Boolean = false) {
        healthJob?.cancel(); hotspotJob?.cancel(); notifJob?.cancel()
        TrafficMonitor.stop()
        if (!keepProxyServers) { proxy.stopAll(); VpnState.proxy.value = ProxyStatus() }
        HotspotForwarder.remove(); VpnState.hotspot.value = HotspotStatus.Idle
        runCatching { box?.close() }; box = null
        platform?.close(); platform = null
        VpnState.pingMs.value = null
        VpnState.activeConfig.value = null
    }

    private fun ensureSetup() {
        if (setupDone) return
        val work = java.io.File(filesDir, "box").apply { mkdirs() }
        Libbox.setup(SetupOptions().also {
            it.basePath = filesDir.path; it.workingPath = work.path; it.tempPath = cacheDir.path
            it.fixAndroidStack = true
        })
        setupDone = true
    }

    /** Pings through the tunnel; after 3 consecutive failures with a working underlying network, restarts the engine. */
    private fun startHealthCheck() {
        healthJob?.cancel()
        healthJob = scope.launch {
            var fails = 0
            delay(3000)
            while (isActive) {
                val ms = NetworkUtils.httpPing()
                VpnState.pingMs.value = ms
                if (ms != null) { fails = 0; reconnects = 0 }
                else if (NetworkUtils.hasUnderlyingNetwork(this@ZyroVpnService)) fails++
                if (fails >= 3 && settings.state.value.autoReconnect) {
                    if (reconnects >= MAX_RECONNECTS) {
                        disconnectWithError("Connection lost; $MAX_RECONNECTS reconnect attempts failed"); break
                    }
                    reconnects++
                    delay(reconnects * 2000L)
                    launch { reconnect() }
                    break
                }
                delay(10_000)
            }
        }
    }

    private suspend fun disconnectWithError(msg: String) = lock.withLock {
        teardown()
        VpnState.status.value = VpnStatus.Error(msg)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---- proxy sharing (Mode A) ------------------------------------------------------------

    private fun creds(): ProxyServer.Creds? = settings.state.value.let {
        if (it.proxyAuth && it.proxyUser.isNotBlank() && it.proxyPass.isNotBlank()) ProxyServer.Creds(it.proxyUser, it.proxyPass) else null
    }

    private fun startProxy(kind: String?) {
        if (VpnState.status.value != VpnStatus.Connected) {
            VpnState.proxy.value = VpnState.proxy.value.copy(error = "Connect the VPN first"); return
        }
        val s = settings.state.value
        try {
            if (kind == "http") proxy.startHttp(s.httpPort, creds()) else proxy.startSocks(s.socksPort, creds())
            VpnState.proxy.value = ProxyStatus(
                httpPort = if (proxy.httpRunning) s.httpPort else null,
                socksPort = if (proxy.socksRunning) s.socksPort else null)
        } catch (e: Exception) {
            VpnState.proxy.value = VpnState.proxy.value.copy(error = "Cannot start proxy: ${e.message}")
        }
    }

    private fun stopProxy(kind: String?) {
        if (kind == "http") proxy.stopHttp() else proxy.stopSocks()
        VpnState.proxy.value = ProxyStatus(
            httpPort = if (proxy.httpRunning) settings.state.value.httpPort else null,
            socksPort = if (proxy.socksRunning) settings.state.value.socksPort else null)
    }

    // ---- full hotspot sharing (Mode B, root only) ------------------------------------------

    private fun applyHotspot() {
        if (VpnState.status.value != VpnStatus.Connected) {
            VpnState.hotspot.value = HotspotStatus.Failed("Connect the VPN first"); return
        }
        val tun = NetworkUtils.vpnInterfaceName(this)
        VpnState.hotspot.value = HotspotForwarder.apply(tun)
        hotspotJob?.cancel()
        if (VpnState.hotspot.value is HotspotStatus.RulesApplied || VpnState.hotspot.value is HotspotStatus.Forwarding) {
            hotspotJob = scope.launch { while (isActive) { delay(3000); VpnState.hotspot.value = HotspotForwarder.poll() } }
        }
    }

    private fun removeHotspot() {
        hotspotJob?.cancel(); HotspotForwarder.remove(); VpnState.hotspot.value = HotspotStatus.Idle
    }

    // ---- notification ------------------------------------------------------------------------

    /** Live speed in the notification (real counters from TrafficMonitor, updated about once a second). */
    private fun startNotifUpdates() {
        notifJob?.cancel()
        notifJob = scope.launch {
            VpnState.traffic.collect { t ->
                if (VpnState.status.value == VpnStatus.Connected) {
                    val cfg = VpnState.activeConfig.value
                    val flag = cfg?.country?.let { flagEmoji(it) + " " } ?: ""
                    foreground("\u2191 ${fmtSpeed(t.upSpeed)}    \u2193 ${fmtSpeed(t.downSpeed)}", "$flag${cfg?.name ?: "ZYRO VPN"}")
                }
            }
        }
    }

    /** Finds the server's country once (sends only the server IP to ipwho.is) and stores it with the config. */
    private fun lookupCountry(cfg: ProxyConfig) {
        if (cfg.country != null) return
        scope.launch {
            val cc = GeoLookup.countryCode(cfg.host) ?: return@launch
            val updated = cfg.copy(country = cc)
            ConfigStore.get(this@ZyroVpnService).upsert(updated)
            if (VpnState.activeConfig.value?.id == cfg.id) VpnState.activeConfig.value = updated
        }
    }

    private fun foreground(text: String, title: String = "ZYRO VPN") {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, ZyroVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_vpn).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, "Disconnect", stop).build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }
}
