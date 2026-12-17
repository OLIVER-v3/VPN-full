package com.zyro.vpn.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL

object NetworkUtils {
    data class LocalIp(val iface: String, val ip: String)

    /** Non-VPN, non-cellular IPv4 addresses (Wi-Fi, hotspot, USB/BT tethering, Ethernet). */
    fun localIpv4(): List<LocalIp> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && listOf("tun", "rmnet", "ccmni", "dummy", "lo").none { p -> it.name.startsWith(p) } }
            .flatMap { ni -> ni.inetAddresses.toList()
                .filter { it is java.net.Inet4Address && !it.isLinkLocalAddress }
                .map { LocalIp(ni.name, it.hostAddress ?: "") } }
    } catch (e: Exception) { emptyList() }

    private fun underlying(cm: ConnectivityManager) = cm.allNetworks.firstOrNull {
        val c = cm.getNetworkCapabilities(it)
        c != null && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun hasUnderlyingNetwork(ctx: Context): Boolean =
        underlying(ctx.getSystemService(ConnectivityManager::class.java)) != null

    /** Name of the VPN tun interface (from ConnectivityManager, works without root). */
    fun vpnInterfaceName(ctx: Context): String? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
            ?.let { cm.getLinkProperties(it)?.interfaceName }
    }

    /** TCP connect time to the server, bypassing the VPN (uses the underlying network). Null on failure. */
    fun tcpPing(ctx: Context, host: String, port: Int, timeoutMs: Int = 5000): Int? = try {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val s = underlying(cm)?.socketFactory?.createSocket() ?: Socket()
        val t0 = System.nanoTime()
        s.use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        ((System.nanoTime() - t0) / 1_000_000).toInt()
    } catch (e: Exception) { null }

    /** HTTP 204 round trip through whatever route the app currently has (the VPN, when connected). */
    fun httpPing(timeoutMs: Int = 5000): Int? = try {
        val c = URL("https://www.gstatic.com/generate_204").openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.useCaches = false
        val t0 = System.nanoTime()
        val code = c.responseCode
        c.disconnect()
        if (code == 204) ((System.nanoTime() - t0) / 1_000_000).toInt() else null
    } catch (e: Exception) { null }
}
