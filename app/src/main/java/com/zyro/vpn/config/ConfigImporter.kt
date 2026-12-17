package com.zyro.vpn.config

import android.content.Context
import android.net.Uri
import java.net.HttpURLConnection
import java.net.URL

data class ImportResult(val added: List<ProxyConfig>, val errors: List<String>)

object ConfigImporter {
    private const val MAX_BYTES = 2 * 1024 * 1024

    fun fromText(text: String): ImportResult {
        val (ok, err) = ConfigParser.parseMany(text)
        return ImportResult(ok, err)
    }

    /** Blocking: call from a background dispatcher. */
    fun fromUrl(url: String): ImportResult {
        val u = try { URL(url.trim()) } catch (e: Exception) { throw ConfigException("Invalid URL") }
        if (u.protocol != "https" && u.protocol != "http") throw ConfigException("Only http(s) URLs are supported")
        val conn = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 15000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ZYRO-VPN/0.1")
        }
        try {
            if (conn.responseCode !in 200..299) throw ConfigException("Server returned HTTP ${conn.responseCode}")
            val bytes = conn.inputStream.use { it.readNBytesLimited(MAX_BYTES) }
            return fromText(bytes.toString(Charsets.UTF_8))
        } catch (e: ConfigException) { throw e
        } catch (e: Exception) { throw ConfigException("Download failed: ${e.message}") } finally { conn.disconnect() }
    }

    fun fromFile(ctx: Context, uri: Uri): ImportResult {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readNBytesLimited(MAX_BYTES) }
            ?: throw ConfigException("Cannot open file")
        return fromText(bytes.toString(Charsets.UTF_8))
    }

    private fun java.io.InputStream.readNBytesLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (true) {
            val n = read(buf); if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw ConfigException("Content is too large (limit 2 MB)")
        }
        return out.toByteArray()
    }
}
