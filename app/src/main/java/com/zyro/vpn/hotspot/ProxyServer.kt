package com.zyro.vpn.hotspot

import com.zyro.vpn.utils.B64
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import kotlin.concurrent.thread

/**
 * HTTP (CONNECT + plain HTTP) and SOCKS5 (CONNECT) proxy servers bound to 0.0.0.0.
 * Upstream sockets are ordinary app sockets, so they enter the VPN tunnel like any other app traffic.
 */
class ProxyServer {
    class Creds(val user: String, val pass: String)

    @Volatile private var httpSock: ServerSocket? = null
    @Volatile private var socksSock: ServerSocket? = null
    val httpRunning get() = httpSock?.isClosed == false
    val socksRunning get() = socksSock?.isClosed == false

    @Synchronized fun startHttp(port: Int, creds: Creds?) {
        stopHttp(); httpSock = listen(port) { handleHttp(it, creds) }
    }
    @Synchronized fun startSocks(port: Int, creds: Creds?) {
        stopSocks(); socksSock = listen(port) { handleSocks(it, creds) }
    }
    @Synchronized fun stopHttp() { runCatching { httpSock?.close() }; httpSock = null }
    @Synchronized fun stopSocks() { runCatching { socksSock?.close() }; socksSock = null }
    fun stopAll() { stopHttp(); stopSocks() }

    private fun listen(port: Int, handler: (Socket) -> Unit): ServerSocket {
        val s = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) } // throws if port busy
        thread(isDaemon = true, name = "zyro-proxy-$port") {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: IOException) { break }
                thread(isDaemon = true) { handler(c) }
            }
        }
        return s
    }

    // ---------------- HTTP ----------------

    private fun readHead(inp: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 16384) {
            val b = inp.read(); if (b < 0) return null
            sb.append(b.toChar())
            if (sb.endsWith("\r\n\r\n")) return sb.substring(0, sb.length - 4)
        }
        return null
    }

    private fun authOk(header: String?, c: Creds): Boolean {
        val v = header ?: return false
        if (!v.startsWith("Basic ", ignoreCase = true)) return false
        return B64.decodeString(v.substring(6).trim()) == "${c.user}:${c.pass}"
    }

    private fun handleHttp(c: Socket, creds: Creds?) {
        var up: Socket? = null
        try {
            c.soTimeout = 30_000
            val inp = BufferedInputStream(c.getInputStream()); val out = c.getOutputStream()
            val head = readHead(inp) ?: return
            val lines = head.split("\r\n")
            val req = lines[0].split(" ")
            if (req.size < 3) return
            val hdr = lines.drop(1).filter { it.contains(":") }
                .associate { it.substringBefore(":").trim().lowercase() to it.substringAfter(":").trim() }
            if (creds != null && !authOk(hdr["proxy-authorization"], creds)) {
                out.write(("HTTP/1.1 407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"ZYRO\"\r\n" +
                    "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray()); return
            }
            if (req[0].equals("CONNECT", true)) {
                val host = req[1].substringBeforeLast(":"); val port = req[1].substringAfterLast(":").toIntOrNull() ?: 443
                up = connectUpstream(host, port)
                if (up == null) { out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray()); return }
                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray()); out.flush()
            } else {
                val u = try { URI(req[1]) } catch (e: Exception) { null }
                if (u?.host == null) { out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".toByteArray()); return }
                up = connectUpstream(u.host, if (u.port > 0) u.port else 80)
                if (up == null) { out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray()); return }
                val path = (u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
                val kept = lines.drop(1).filterNot {
                    val l = it.lowercase(); l.startsWith("proxy-") || l.startsWith("connection:") }
                val newHead = (listOf("${req[0]} $path ${req[2]}") + kept + listOf("Connection: close")).joinToString("\r\n") + "\r\n\r\n"
                up.getOutputStream().write(newHead.toByteArray()); up.getOutputStream().flush()
            }
            pipe(c, inp, up)
        } catch (e: Exception) {
        } finally { runCatching { up?.close() }; runCatching { c.close() } }
    }

    // ---------------- SOCKS5 ----------------

    private fun handleSocks(c: Socket, creds: Creds?) {
        var up: Socket? = null
        try {
            c.soTimeout = 30_000
            val inp = BufferedInputStream(c.getInputStream()); val out = c.getOutputStream()
            if (inp.read() != 5) return
            val methods = ByteArray(inp.read().also { if (it < 0) return }); readFully(inp, methods)
            val want = if (creds != null) 2 else 0
            if (!methods.any { it.toInt() == want }) { out.write(byteArrayOf(5, -1)); return }
            out.write(byteArrayOf(5, want.toByte()))
            if (creds != null) {
                if (inp.read() != 1) return
                val user = String(ByteArray(inp.read()).also { readFully(inp, it) })
                val pass = String(ByteArray(inp.read()).also { readFully(inp, it) })
                if (user != creds.user || pass != creds.pass) { out.write(byteArrayOf(1, 1)); return }
                out.write(byteArrayOf(1, 0))
            }
            val hdr = ByteArray(4); readFully(inp, hdr)
            if (hdr[0].toInt() != 5 || hdr[1].toInt() != 1) { reply(out, 7); return } // CONNECT only
            val host = when (hdr[3].toInt()) {
                1 -> ByteArray(4).also { readFully(inp, it) }.joinToString(".") { (it.toInt() and 0xFF).toString() }
                3 -> String(ByteArray(inp.read()).also { readFully(inp, it) })
                4 -> java.net.InetAddress.getByAddress(ByteArray(16).also { readFully(inp, it) }).hostAddress ?: return
                else -> { reply(out, 8); return }
            }
            val port = (inp.read() shl 8) or inp.read()
            up = connectUpstream(host, port)
            if (up == null) { reply(out, 4); return }
            reply(out, 0)
            pipe(c, inp, up)
        } catch (e: Exception) {
        } finally { runCatching { up?.close() }; runCatching { c.close() } }
    }

    private fun reply(out: java.io.OutputStream, code: Int) {
        out.write(byteArrayOf(5, code.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)); out.flush()
    }

    private fun readFully(i: InputStream, b: ByteArray) {
        var n = 0
        while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) throw IOException("eof"); n += r }
    }

    // ---------------- shared ----------------

    private fun connectUpstream(host: String, port: Int): Socket? = try {
        Socket().apply { connect(InetSocketAddress(host, port), 15_000) }
    } catch (e: Exception) { null }

    private fun pipe(client: Socket, clientIn: InputStream, up: Socket) {
        client.soTimeout = 300_000; up.soTimeout = 300_000
        val t = thread(isDaemon = true) {
            runCatching { copy(clientIn, up.getOutputStream()) }
            runCatching { up.shutdownOutput() }
        }
        runCatching { copy(up.getInputStream(), client.getOutputStream()) }
        runCatching { client.shutdownOutput() }
        t.join(2000)
    }

    private fun copy(i: InputStream, o: java.io.OutputStream) {
        val buf = ByteArray(16 * 1024)
        while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); o.flush() }
    }
}
