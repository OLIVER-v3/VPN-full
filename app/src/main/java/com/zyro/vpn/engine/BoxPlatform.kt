package com.zyro.vpn.engine

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface

private class Strings(items: List<String>) : StringIterator {
    private val it = items.iterator(); private val n = items.size
    override fun len(): Int = n
    override fun hasNext(): Boolean = it.hasNext()
    override fun next(): String = it.next()
}

private class Interfaces(items: List<io.nekohasekai.libbox.NetworkInterface>) : NetworkInterfaceIterator {
    private val it = items.iterator()
    override fun hasNext(): Boolean = it.hasNext()
    override fun next(): io.nekohasekai.libbox.NetworkInterface = it.next()
}

/**
 * Bridges libbox to Android: creates the TUN via VpnService, protects sockets (no routing loops),
 * and reports the default network / interfaces.
 * NOTE: method set follows libbox of sing-box 1.11.x; if a future tag changes PlatformInterface the compiler will say so.
 */
class BoxPlatform(
    private val service: VpnService,
    private val newBuilder: () -> VpnService.Builder,
) : PlatformInterface {
    private val cm = service.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun close() { callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }; callback = null }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true
    override fun autoDetectInterfaceControl(fd: Int) { if (!service.protect(fd)) error("protect(fd) failed") }

    override fun openTun(options: TunOptions): Int {
        if (VpnService.prepare(service) != null) error("VPN permission is not granted")
        val b = newBuilder().setSession("ZYRO VPN").setMtu(options.mtu)
        val v4 = options.inet4Address
        var has4 = false
        while (v4.hasNext()) { val a = v4.next(); b.addAddress(a.address(), a.prefix()); has4 = true }
        val v6 = options.inet6Address
        var has6 = false
        while (v6.hasNext()) { val a = v6.next(); b.addAddress(a.address(), a.prefix()); has6 = true }
        if (options.autoRoute) {
            b.addDnsServer(options.dnsServerAddress.value)
            if (has4) b.addRoute("0.0.0.0", 0)
            if (has6) b.addRoute("::", 0)
        }
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        val pfd = b.establish() ?: error("Could not establish the VPN interface (permission revoked?)")
        return pfd.detachFd()
    }

    override fun writeLog(message: String) { android.util.Log.i("ZYRO-box", message) }
    override fun useProcFS(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    override fun findConnectionOwner(
        ipProtocol: Int, sourceAddress: String, sourcePort: Int, destinationAddress: String, destinationPort: Int,
    ): Int {
        if (Build.VERSION.SDK_INT < 29) error("unsupported")
        return cm.getConnectionOwnerUid(ipProtocol, InetSocketAddress(sourceAddress, sourcePort),
            InetSocketAddress(destinationAddress, destinationPort))
    }

    override fun packageNameByUid(uid: Int): String =
        service.packageManager.getPackagesForUid(uid)?.firstOrNull() ?: error("package not found")

    @Suppress("DEPRECATION")
    override fun uidByPackageName(packageName: String): Int =
        service.packageManager.getPackageUid(packageName, 0)

    override fun usePlatformDefaultInterfaceMonitor(): Boolean = true

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        fun push(n: Network?) {
            val lp = n?.let { cm.getLinkProperties(it) }
            val name = lp?.interfaceName
            if (n == null || name == null) { listener.updateDefaultInterface("", -1, false, false); return }
            val idx = runCatching { NetworkInterface.getByName(name)?.index }.getOrNull() ?: 0
            val metered = cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
            listener.updateDefaultInterface(name, idx, metered, false)
        }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = push(network)
            override fun onLost(network: Network) = push(null)
            override fun onLinkPropertiesChanged(network: Network, lp: android.net.LinkProperties) = push(network)
        }
        callback = cb
        cm.registerDefaultNetworkCallback(cb)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) = close()

    override fun usePlatformInterfaceGetter(): Boolean = true

    override fun getInterfaces(): NetworkInterfaceIterator {
        val javaIfaces = NetworkInterface.getNetworkInterfaces().toList()
        val out = mutableListOf<io.nekohasekai.libbox.NetworkInterface>()
        for (n in cm.allNetworks) {
            val lp = cm.getLinkProperties(n) ?: continue
            val caps = cm.getNetworkCapabilities(n) ?: continue
            val name = lp.interfaceName ?: continue
            val ji = javaIfaces.find { it.name == name } ?: continue
            out += io.nekohasekai.libbox.NetworkInterface().apply {
                this.name = name
                index = ji.index
                runCatching { mtu = ji.mtu }
                dnsServer = Strings(lp.dnsServers.mapNotNull { it.hostAddress })
                type = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                    else -> Libbox.InterfaceTypeOther
                }
                addresses = Strings(ji.interfaceAddresses.map { it.toPrefix() })
                flags = 0
                metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        }
        return Interfaces(out)
    }

    private fun InterfaceAddress.toPrefix(): String {
        val a = address
        val host = if (a is Inet6Address) a.hostAddress?.substringBefore('%') else a.hostAddress
        return "$host/$networkPrefixLength"
    }

    override fun underNetworkExtension(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun readWIFIState(): WIFIState? = null
    override fun systemCertificates(): StringIterator = Strings(emptyList())
    override fun clearDNSCache() {}
    override fun sendNotification(notification: io.nekohasekai.libbox.Notification) {}
}
