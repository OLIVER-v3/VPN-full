package com.zyro.vpn.config

import com.zyro.vpn.utils.B64
import org.json.JSONObject
import java.net.URLEncoder

object ConfigExporter {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun hostFmt(h: String) = if (h.contains(':')) "[$h]" else h

    private fun query(c: ProxyConfig): String {
        val p = linkedMapOf<String, String?>()
        p["type"] = c.network
        p["security"] = when { c.reality -> "reality"; c.tls -> "tls"; else -> "none" }
        p["sni"] = c.sni; p["fp"] = c.fingerprint; p["pbk"] = c.realityPublicKey; p["sid"] = c.realityShortId
        p["flow"] = c.flow; p["path"] = c.path; p["host"] = c.hostHeader; p["serviceName"] = c.serviceName
        p["alpn"] = c.alpn.takeIf { it.isNotEmpty() }?.joinToString(",")
        if (c.allowInsecure) p["allowInsecure"] = "1"
        return p.filterValues { !it.isNullOrBlank() }.entries.joinToString("&") { "${it.key}=${enc(it.value!!)}" }
    }

    fun toUri(c: ProxyConfig): String {
        val tag = "#" + enc(c.name)
        val hp = "${hostFmt(c.host)}:${c.port}"
        return when (c.protocol) {
            Protocol.VLESS -> "vless://${enc(c.uuid ?: "")}@$hp?${query(c)}$tag"
            Protocol.TROJAN -> "trojan://${enc(c.password ?: "")}@$hp?${query(c)}$tag"
            Protocol.VMESS -> {
                val j = JSONObject().put("v", "2").put("ps", c.name).put("add", c.host).put("port", c.port.toString())
                    .put("id", c.uuid).put("aid", c.alterId.toString()).put("scy", c.security ?: "auto")
                    .put("net", c.network).put("type", "none").put("host", c.hostHeader ?: "")
                    .put("path", if (c.network == "grpc") c.serviceName ?: "" else c.path ?: "")
                    .put("tls", if (c.tls) "tls" else "").put("sni", c.sni ?: "").put("fp", c.fingerprint ?: "")
                    .put("alpn", c.alpn.joinToString(","))
                "vmess://" + B64.encode(j.toString().toByteArray())
            }
            Protocol.SHADOWSOCKS ->
                "ss://" + B64.encode("${c.method}:${c.password}".toByteArray(), urlSafe = true, pad = false) + "@$hp$tag"
            Protocol.SOCKS, Protocol.HTTP -> {
                val scheme = if (c.protocol == Protocol.SOCKS) "socks5" else if (c.tls) "https" else "http"
                val ui = if (c.username != null) "${enc(c.username)}:${enc(c.password ?: "")}@" else ""
                "$scheme://$ui$hp$tag"
            }
        }
    }
}
