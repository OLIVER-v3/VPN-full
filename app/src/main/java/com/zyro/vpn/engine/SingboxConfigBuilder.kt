package com.zyro.vpn.engine

import com.zyro.vpn.config.Protocol
import com.zyro.vpn.config.ProxyConfig
import org.json.JSONArray
import org.json.JSONObject

data class BuildOptions(
    val remoteDns: String = "tls://8.8.8.8",
    val ipv6: Boolean = false,
    val mtu: Int = 1500,
    val bypassLan: Boolean = true,
)

/** Builds a sing-box (1.11.x format) JSON config for a TUN-based Android VPN. */
object SingboxConfigBuilder {

    fun build(c: ProxyConfig, o: BuildOptions = BuildOptions()): String {
        val addr = JSONArray().put("172.19.0.1/30").also { if (o.ipv6) it.put("fdfe:dcba:9876::1/126") }
        val rules = JSONArray()
            .put(JSONObject().put("action", "sniff"))
            .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        if (o.bypassLan) rules.put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
        val root = JSONObject()
            .put("log", JSONObject().put("level", "warn"))
            .put("dns", JSONObject()
                .put("servers", JSONArray()
                    .put(JSONObject().put("tag", "remote").put("address", o.remoteDns).put("detour", "proxy"))
                    .put(JSONObject().put("tag", "local").put("address", "local").put("detour", "direct")))
                .put("rules", JSONArray().put(JSONObject().put("outbound", "any").put("server", "local")))
                .put("strategy", if (o.ipv6) "prefer_ipv4" else "ipv4_only"))
            .put("inbounds", JSONArray().put(JSONObject()
                .put("type", "tun").put("tag", "tun-in").put("address", addr).put("mtu", o.mtu)
                .put("auto_route", true).put("strict_route", true).put("stack", "mixed")))
            .put("outbounds", JSONArray()
                .put(outbound(c).put("tag", "proxy"))
                .put(JSONObject().put("type", "direct").put("tag", "direct")))
            .put("route", JSONObject()
                .put("auto_detect_interface", true).put("final", "proxy").put("rules", rules))
        return root.toString(2)
    }

    fun outbound(c: ProxyConfig): JSONObject {
        val o = JSONObject().put("server", c.host).put("server_port", c.port)
        when (c.protocol) {
            Protocol.VLESS -> { o.put("type", "vless").put("uuid", c.uuid); c.flow?.let { o.put("flow", it) } }
            Protocol.VMESS -> o.put("type", "vmess").put("uuid", c.uuid)
                .put("security", c.security ?: "auto").put("alter_id", c.alterId)
            Protocol.TROJAN -> o.put("type", "trojan").put("password", c.password)
            Protocol.SHADOWSOCKS -> o.put("type", "shadowsocks").put("method", c.method).put("password", c.password)
            Protocol.SOCKS -> { o.put("type", "socks").put("version", "5")
                c.username?.let { o.put("username", it) }; c.password?.let { o.put("password", it) } }
            Protocol.HTTP -> { o.put("type", "http")
                c.username?.let { o.put("username", it) }; c.password?.let { o.put("password", it) } }
        }
        if (c.protocol in setOf(Protocol.VLESS, Protocol.VMESS, Protocol.TROJAN, Protocol.HTTP) && c.tls) o.put("tls", tls(c))
        if (c.protocol in setOf(Protocol.VLESS, Protocol.VMESS, Protocol.TROJAN)) transport(c)?.let { o.put("transport", it) }
        return o
    }

    private fun tls(c: ProxyConfig): JSONObject {
        val t = JSONObject().put("enabled", true).put("server_name", c.sni ?: c.hostHeader ?: c.host)
        if (c.allowInsecure) t.put("insecure", true)
        if (c.alpn.isNotEmpty()) t.put("alpn", JSONArray(c.alpn))
        val fp = c.fingerprint ?: if (c.reality) "chrome" else null
        if (fp != null) t.put("utls", JSONObject().put("enabled", true).put("fingerprint", fp))
        if (c.reality) t.put("reality", JSONObject().put("enabled", true)
            .put("public_key", c.realityPublicKey).put("short_id", c.realityShortId ?: ""))
        return t
    }

    private fun transport(c: ProxyConfig): JSONObject? = when (c.network) {
        "ws" -> JSONObject().put("type", "ws").put("path", c.path ?: "/").also {
            c.hostHeader?.let { h -> it.put("headers", JSONObject().put("Host", h)) } }
        "grpc" -> JSONObject().put("type", "grpc").put("service_name", c.serviceName ?: "")
        "httpupgrade" -> JSONObject().put("type", "httpupgrade").put("path", c.path ?: "/")
            .also { c.hostHeader?.let { h -> it.put("host", h) } }
        else -> null
    }
}
