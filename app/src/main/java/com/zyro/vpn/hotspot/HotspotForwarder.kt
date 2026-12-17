package com.zyro.vpn.hotspot

import com.zyro.vpn.vpn.HotspotStatus
import java.net.InetAddress
import kotlin.concurrent.thread

object RootShell {
    fun run(cmd: String, timeoutMs: Long = 8000): Pair<Int, String> {
    return try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = StringBuilder()
        val reader = thread(isDaemon = true) { out.append(p.inputStream.bufferedReader().readText()) }
        val end = System.currentTimeMillis() + timeoutMs
        var code: Int
        while (true) {
            try { code = p.exitValue(); break } catch (e: IllegalThreadStateException) {
                if (System.currentTimeMillis() > end) { p.destroy(); return -1 to "timeout" }
                Thread.sleep(50)
            }
        }
        reader.join(1000)
        code to out.toString().trim()
    } catch (e: Exception) { -1 to (e.message ?: "su unavailable") }
    }

    fun available(): Boolean = run("id").let { it.first == 0 && it.second.contains("uid=0") }
}

data class HotspotCapability(
    val root: Boolean, val ap: String?, val subnet: String?, val reason: String?,
) { val supported get() = reason == null }

/**
 * Mode B: routes tethered clients through the VPN tunnel using policy routing + iptables NAT. ROOT ONLY.
 * Android gives ordinary apps no API to do this, so without root this reports "unsupported" and never pretends.
 * "Forwarding" is reported only after the FORWARD rule's packet counter proves client packets crossed ap -> tun.
 */
object HotspotForwarder {
    private const val TABLE = 2022
    private const val PRIO = 9000
    private val apName = Regex("^(ap\\d+|swlan\\d+|wlan[1-9]\\d*|rndis\\d+|bt-pan|softap\\d+)$")

    private data class Applied(val ap: String, val tun: String, val subnet: String)
    @Volatile private var applied: Applied? = null

    /** Blocking (runs su). Call from a background thread. */
    fun detect(): HotspotCapability {
        if (!RootShell.available()) return HotspotCapability(false, null, null,
            "Root access was not granted. Android does not let normal apps route tethered clients through a VPN, " +
                "so Full VPN Hotspot is unsupported on this device. Use Proxy Sharing (Mode A) instead.")
        val (_, addr) = RootShell.run("ip -o -4 addr show")
        val line = addr.lines().firstOrNull { l -> l.trim().split(Regex("\\s+")).getOrNull(1)?.let { apName.matches(it) } == true }
            ?: return HotspotCapability(true, null, null, "Root is available, but no active hotspot/tethering interface was found. Turn on the hotspot first.")
        val t = line.trim().split(Regex("\\s+"))
        val ap = t[1]
        val cidr = t.getOrNull(t.indexOf("inet") + 1) ?: return HotspotCapability(true, null, null, "Could not read hotspot address")
        return HotspotCapability(true, ap, subnetOf(cidr), null)
    }

    private fun subnetOf(cidr: String): String {
        val ip = cidr.substringBefore('/'); val len = cidr.substringAfter('/').toInt()
        val b = InetAddress.getByName(ip).address
        val mask = if (len == 0) 0 else (-1 shl (32 - len))
        val n = ((b[0].toInt() and 0xFF) shl 24) or ((b[1].toInt() and 0xFF) shl 16) or ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
        val net = n and mask
        return "${(net ushr 24) and 0xFF}.${(net ushr 16) and 0xFF}.${(net ushr 8) and 0xFF}.${net and 0xFF}/$len"
    }

    fun apply(tun: String?): HotspotStatus {
        if (tun == null) return HotspotStatus.Failed("VPN interface not found")
        val cap = detect()
        if (!cap.supported) return HotspotStatus.Failed(cap.reason!!)
        val ap = cap.ap!!; val subnet = cap.subnet!!
        remove()
        val cmds = listOf(
            "sysctl -w net.ipv4.ip_forward=1",
            "ip rule add from $subnet lookup $TABLE priority $PRIO",
            "ip route replace default dev $tun table $TABLE",
            "iptables -t nat -I POSTROUTING 1 -s $subnet -o $tun -j MASQUERADE",
            "iptables -I FORWARD 1 -i $ap -o $tun -j ACCEPT",
            "iptables -I FORWARD 1 -i $tun -o $ap -m state --state ESTABLISHED,RELATED -j ACCEPT",
        )
        applied = Applied(ap, tun, subnet)
        for (c in cmds) {
            val (code, out) = RootShell.run(c)
            if (code != 0) { remove(); return HotspotStatus.Failed("Command failed: $c\n$out") }
        }
        return poll()
    }

    fun poll(): HotspotStatus {
        val a = applied ?: return HotspotStatus.Idle
        val (code, out) = RootShell.run("iptables -vnxL FORWARD")
        if (code != 0) return HotspotStatus.Failed("Cannot read iptables counters: $out")
        var pkts = 0L
        for (l in out.lines()) {
            val t = l.trim().split(Regex("\\s+"))
            if (t.size > 7 && t[2] == "ACCEPT" && t[5] == a.ap && t[6] == a.tun) pkts = t[0].toLongOrNull() ?: 0
        }
        return if (pkts > 0) HotspotStatus.Forwarding(a.ap, a.tun, pkts) else HotspotStatus.RulesApplied(a.ap, a.tun)
    }

    fun remove() {
        val a = applied ?: return
        applied = null
        listOf(
            "ip rule del from ${a.subnet} lookup $TABLE priority $PRIO",
            "ip route flush table $TABLE",
            "iptables -t nat -D POSTROUTING -s ${a.subnet} -o ${a.tun} -j MASQUERADE",
            "iptables -D FORWARD -i ${a.ap} -o ${a.tun} -j ACCEPT",
            "iptables -D FORWARD -i ${a.tun} -o ${a.ap} -m state --state ESTABLISHED,RELATED -j ACCEPT",
        ).forEach { RootShell.run(it) }
    }
}
