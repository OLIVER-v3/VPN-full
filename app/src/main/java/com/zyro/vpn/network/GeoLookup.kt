package com.zyro.vpn.network

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

object GeoLookup {
    /** Blocking. Returns a 2-letter country code for the server host, or null. Only the server IP is sent. */
    fun countryCode(host: String): String? {
        return try {
            val ip = InetAddress.getByName(host).hostAddress ?: return null
            val c = URL("https://ipwho.is/$ip?fields=success,country_code").openConnection() as HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 6000
            val body = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            val j = JSONObject(body)
            if (j.optBoolean("success", false)) j.optString("country_code").takeIf { it.length == 2 } else null
        } catch (e: Exception) { null }
    }
}
