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
)

class SettingsStore private constructor(ctx: Context) {
    private val p = SecurePrefs.get(ctx)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            p.getBoolean("dark", d.darkTheme), p.getBoolean("autoConnect", d.autoConnect),
            p.getBoolean("autoReconnect", d.autoReconnect), p.getBoolean("boot", d.startOnBoot),
            p.getString("dns", d.dns) ?: d.dns, p.getBoolean("ipv6", d.ipv6), p.getInt("mtu", d.mtu),
            p.getBoolean("bypassLan", d.bypassLan), p.getInt("httpPort", d.httpPort), p.getInt("socksPort", d.socksPort),
            p.getBoolean("proxyAuth", d.proxyAuth), p.getString("proxyUser", "") ?: "", p.getString("proxyPass", "") ?: "",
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
            .putString("proxyPass", s.proxyPass).apply()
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
