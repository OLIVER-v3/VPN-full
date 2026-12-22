package com.zyro.vpn.config

import java.util.UUID

enum class Protocol { VLESS, VMESS, TROJAN, SHADOWSOCKS, SOCKS, HTTP }

data class ProxyConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: Protocol,
    val host: String,
    val port: Int,
    val uuid: String? = null,
    val password: String? = null,
    val username: String? = null,
    val method: String? = null,
    val alterId: Int = 0,
    val security: String? = null,
    val flow: String? = null,
    val network: String = "tcp",
    val tls: Boolean = false,
    val reality: Boolean = false,
    val sni: String? = null,
    val hostHeader: String? = null,
    val path: String? = null,
    val serviceName: String? = null,
    val fingerprint: String? = null,
    val alpn: List<String> = emptyList(),
    val realityPublicKey: String? = null,
    val realityShortId: String? = null,
    val allowInsecure: Boolean = false,
    val country: String? = null,
)

class ConfigException(message: String) : Exception(message)
