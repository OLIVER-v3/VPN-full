package com.zyro.vpn.config

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

fun ProxyConfig.toJson(): JSONObject = JSONObject().apply {
    put("id", id); put("name", name); put("protocol", protocol.name); put("host", host); put("port", port)
    put("uuid", uuid); put("password", password); put("username", username); put("method", method)
    put("alterId", alterId); put("security", security); put("flow", flow); put("network", network)
    put("tls", tls); put("reality", reality); put("sni", sni); put("hostHeader", hostHeader)
    put("path", path); put("serviceName", serviceName); put("fingerprint", fingerprint)
    put("alpn", JSONArray(alpn)); put("pbk", realityPublicKey); put("sid", realityShortId)
    put("insecure", allowInsecure); put("country", country)
}

fun configFromJson(j: JSONObject): ProxyConfig = ProxyConfig(
    id = j.getString("id"), name = j.getString("name"), protocol = Protocol.valueOf(j.getString("protocol")),
    host = j.getString("host"), port = j.getInt("port"), uuid = j.str("uuid"), password = j.str("password"),
    username = j.str("username"), method = j.str("method"), alterId = j.optInt("alterId", 0),
    security = j.str("security"), flow = j.str("flow"), network = j.optString("network", "tcp"),
    tls = j.optBoolean("tls"), reality = j.optBoolean("reality"), sni = j.str("sni"),
    hostHeader = j.str("hostHeader"), path = j.str("path"), serviceName = j.str("serviceName"),
    fingerprint = j.str("fingerprint"),
    alpn = j.optJSONArray("alpn")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
    realityPublicKey = j.str("pbk"), realityShortId = j.str("sid"), allowInsecure = j.optBoolean("insecure"), country = j.str("country"),
)
