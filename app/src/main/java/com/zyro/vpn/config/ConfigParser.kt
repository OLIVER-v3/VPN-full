package com.zyro.vpn.config

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import com.zyro.vpn.utils.B64

object ConfigParser {
    private val transports = setOf("tcp", "ws", "grpc", "httpupgrade")

    /** Parses one URI line. Throws ConfigException with a readable message. */
    fun parse(raw: String): ProxyConfig {
        val s = raw.trim()
        if (s.isEmpty()) throw ConfigException("Empty configuration")
        val cfg = when {
            s.startsWith("vless://") -> parseVless(s)
            s.startsWith("vmess://") -> parseVmess(s)
            s.startsWith("trojan://") -> parseTrojan(s)
            s.startsWith("ss://") -> parseSs(s)
            s.startsWith("socks5://") || s.startsWith("socks://") -> parseSimple(s, Protocol.SOCKS)
            s.startsWith("http://") || s.startsWith("https://") -> parseSimple(s, Protocol.HTTP)
            else -> throw ConfigException("Unsupported or unknown scheme")
        }
        validate(cfg)
        return cfg
    }

    /** Parses multiple lines (subscription body, file, clipboard). Returns configs and per-line errors. */
    fun parseMany(text: String): Pair<List<ProxyConfig>, List<String>> {
        val body = tryDecodeB64(text.trim())?.takeIf { it.contains("://") } ?: text
        val ok = mutableListOf<ProxyConfig>()
        val errors = mutableListOf<String>()
        body.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            try { ok += parse(it) } catch (e: ConfigException) { errors += "${it.take(40)}…: ${e.message}" }
        }
        return ok to errors
    }

    fun validate(c: ProxyConfig) {
        if (c.host.isBlank()) throw ConfigException("Server address is missing")
        if (c.port !in 1..65535) throw ConfigException("Invalid port: ${c.port}")
        if (c.network !in transports) throw ConfigException("Unsupported transport: ${c.network}")
        when (c.protocol) {
            Protocol.VLESS, Protocol.VMESS ->
                if (c.uuid.isNullOrBlank() || runCatching { java.util.UUID.fromString(c.uuid) }.isFailure)
                    throw ConfigException("Invalid UUID")
            Protocol.TROJAN -> if (c.password.isNullOrBlank()) throw ConfigException("Password is missing")
            Protocol.SHADOWSOCKS -> if (c.method.isNullOrBlank() || c.password == null)
                throw ConfigException("Shadowsocks method/password missing")
            else -> {}
        }
        if (c.reality && (c.realityPublicKey.isNullOrBlank())) throw ConfigException("REALITY public key (pbk) is missing")
        if (c.network == "grpc" && c.serviceName.isNullOrBlank()) throw ConfigException("gRPC serviceName is missing")
    }

    private fun uri(s: String): URI = try { URI(s) } catch (e: Exception) { throw ConfigException("Malformed URL") }

    private fun query(u: URI): Map<String, String> =
        (u.rawQuery ?: "").split("&").filter { it.contains("=") }.associate {
            val (k, v) = it.split("=", limit = 2); dec(k) to dec(v)
        }

    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")
    private fun name(u: URI, fallback: String) = u.rawFragment?.let(::dec)?.takeIf { it.isNotBlank() } ?: fallback

    private fun parseVless(s: String): ProxyConfig {
        val u = uri(s); val q = query(u)
        val sec = q["security"] ?: "none"
        return ProxyConfig(
            name = name(u, u.host ?: "vless"), protocol = Protocol.VLESS,
            host = u.host ?: "", port = u.port, uuid = u.userInfo?.let(::dec),
            flow = q["flow"]?.takeIf { it.isNotBlank() },
            network = (q["type"] ?: "tcp").lowercase(),
            tls = sec == "tls" || sec == "reality", reality = sec == "reality",
            sni = q["sni"], hostHeader = q["host"], path = q["path"], serviceName = q["serviceName"],
            fingerprint = q["fp"], alpn = q["alpn"]?.split(",") ?: emptyList(),
            realityPublicKey = q["pbk"], realityShortId = q["sid"],
            allowInsecure = q["allowInsecure"] == "1" || q["insecure"] == "1",
        )
    }

    private fun parseVmess(s: String): ProxyConfig {
        val json = tryDecodeB64(s.removePrefix("vmess://")) ?: throw ConfigException("Invalid VMess base64")
        val j = try { JSONObject(json) } catch (e: Exception) { throw ConfigException("Invalid VMess JSON") }
        val net = j.optString("net", "tcp").lowercase().let { if (it == "h2") "http" else it }
        return ProxyConfig(
            name = j.optString("ps").ifBlank { j.optString("add") }, protocol = Protocol.VMESS,
            host = j.optString("add"), port = j.optString("port").toIntOrNull() ?: -1,
            uuid = j.optString("id"), alterId = j.optString("aid", "0").toIntOrNull() ?: 0,
            security = j.optString("scy", "auto").ifBlank { "auto" },
            network = net, tls = j.optString("tls") == "tls",
            sni = j.optString("sni").ifBlank { null }, hostHeader = j.optString("host").ifBlank { null },
            path = j.optString("path").ifBlank { null },
            serviceName = if (net == "grpc") j.optString("path").ifBlank { null } else null,
            fingerprint = j.optString("fp").ifBlank { null },
            alpn = j.optString("alpn").split(",").filter { it.isNotBlank() },
        )
    }

    private fun parseTrojan(s: String): ProxyConfig {
        val u = uri(s); val q = query(u)
        return ProxyConfig(
            name = name(u, u.host ?: "trojan"), protocol = Protocol.TROJAN,
            host = u.host ?: "", port = u.port, password = u.userInfo?.let(::dec),
            network = (q["type"] ?: "tcp").lowercase(), tls = true,
            sni = q["sni"] ?: q["peer"], hostHeader = q["host"], path = q["path"], serviceName = q["serviceName"],
            fingerprint = q["fp"], alpn = q["alpn"]?.split(",") ?: emptyList(),
            allowInsecure = q["allowInsecure"] == "1",
        )
    }

    private fun parseSs(s: String): ProxyConfig {
        val body = s.removePrefix("ss://")
        val frag = body.substringAfter('#', "").let { if (it.isEmpty()) null else dec(it) }
        val main = body.substringBefore('#').substringBefore('?')
        val method: String; val pass: String; val host: String; val port: Int
        if (main.contains('@')) {
            val ui = main.substringBeforeLast('@'); val hp = main.substringAfterLast('@')
            val cred = if (ui.contains(':')) dec(ui) else (tryDecodeB64(ui) ?: throw ConfigException("Invalid SS credentials"))
            method = cred.substringBefore(':'); pass = cred.substringAfter(':', "")
            host = hp.substringBeforeLast(':').trim('[', ']'); port = hp.substringAfterLast(':').toIntOrNull() ?: -1
        } else {
            val d = tryDecodeB64(main) ?: throw ConfigException("Invalid SS base64")
            val ui = d.substringBeforeLast('@'); val hp = d.substringAfterLast('@')
            method = ui.substringBefore(':'); pass = ui.substringAfter(':', "")
            host = hp.substringBeforeLast(':').trim('[', ']'); port = hp.substringAfterLast(':').toIntOrNull() ?: -1
        }
        return ProxyConfig(name = frag ?: host, protocol = Protocol.SHADOWSOCKS, host = host, port = port,
            method = method, password = pass)
    }

    private fun parseSimple(s: String, p: Protocol): ProxyConfig {
        val u = uri(s)
        val ui = u.userInfo?.let(::dec)
        return ProxyConfig(
            name = name(u, u.host ?: p.name), protocol = p, host = u.host ?: "", port = u.port,
            username = ui?.substringBefore(':')?.takeIf { it.isNotEmpty() },
            password = ui?.substringAfter(':', "")?.takeIf { it.isNotEmpty() },
            tls = s.startsWith("https://"),
        )
    }

    private fun tryDecodeB64(s: String): String? = B64.decodeString(s.trim())
}
