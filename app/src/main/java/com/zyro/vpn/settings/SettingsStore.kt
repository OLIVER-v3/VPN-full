package com.zyro.vpn.settings

import android.content.Context
import com.zyro.vpn.utils.SecurePrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.SecureRandom

data class Settings(
    val darkTheme: Boolean = true,
    val autoConnect: Boolean = false,
    val autoReconnect: Boolean = true,
    val startOnBoot: Boolean = false,
    val dns: String = "tls://8.8.8.8",
    val ipv6: Boolean = false,
    val mtu: Int = 1500,
    val bypassLan: Boolean = true,
    val httpPort: Int = 8080,
    val socksPort: Int = 10000,
    val proxyAuth: Boolean = false,
    val proxyUser: String = "",
    val proxyPass: String = "",
    val boost: Boolean = true,
    val multiplex: Boolean = false,
    val snow: Boolean = true,
    val santa: Boolean = true,
)

class SettingsStore private constructor(ctx: Context) {
    private val p = SecurePrefs.get(ctx)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            darkTheme = p.getBoolean("dark", d.darkTheme), autoConnect = p.getBoolean("autoConnect", d.autoConnect),
            autoReconnect = p.getBoolean("autoReconnect", d.autoReconnect), startOnBoot = p.getBoolean("boot", d.startOnBoot),
            dns = p.getString("dns", d.dns) ?: d.dns, ipv6 = p.getBoolean("ipv6", d.ipv6), mtu = p.getInt("mtu", d.mtu),
            bypassLan = p.getBoolean("bypassLan", d.bypassLan), httpPort = p.getInt("httpPort", d.httpPort),
            socksPort = p.getInt("socksPort", d.socksPort), proxyAuth = p.getBoolean("proxyAuth", d.proxyAuth),
            proxyUser = p.getString("proxyUser", "") ?: "", proxyPass = p.getString("proxyPass", "") ?: "",
            boost = p.getBoolean("boost", d.boost), multiplex = p.getBoolean("multiplex", d.multiplex),
            snow = p.getBoolean("snow", d.snow), santa = p.getBoolean("santa", d.santa),
        )
    }

    @Synchronized fun update(f: (Settings) -> Settings) {
        var s = f(_state.value)
        if (s.proxyAuth && (s.proxyUser.isBlank() || s.proxyPass.isBlank())) {
            s = s.copy(proxyUser = "zyro" + random(4), proxyPass = random(12)) // generated, never hardcoded
        }
        p.edit().putBoolean("dark", s.darkTheme).putBoolean("autoConnect", s.autoConnect)
            .putBoolean("autoReconnect", s.autoReconnect).putBoolean("boot", s.startOnBoot)
            .putString("dns", s.dns).putBoolean("ipv6", s.ipv6).putInt("mtu", s.mtu)
            .putBoolean("bypassLan", s.bypassLan).putInt("httpPort", s.httpPort).putInt("socksPort", s.socksPort)
            .putBoolean("proxyAuth", s.proxyAuth).putString("proxyUser", s.proxyUser)
            .putString("proxyPass", s.proxyPass).putBoolean("boost", s.boost)
            .putBoolean("multiplex", s.multiplex).putBoolean("snow", s.snow).putBoolean("santa", s.santa).apply()
        _state.value = s
    }

    private fun random(n: Int): String {
        val chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val r = SecureRandom()
        return (1..n).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }

    companion object {
        fun validDns(v: String) = Regex("^((tls|https|quic|udp|tcp)://)?[A-Za-z0-9._:\\[\\]/-]+$").matches(v.trim())
        @Volatile private var inst: SettingsStore? = null
        fun get(ctx: Context): SettingsStore = inst ?: synchronized(this) {
            inst ?: SettingsStore(ctx.applicationContext).also { inst = it }
        }
    }
}
