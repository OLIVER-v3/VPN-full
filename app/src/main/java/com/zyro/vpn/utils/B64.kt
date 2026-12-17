package com.zyro.vpn.utils

import java.io.ByteArrayOutputStream

/** Pure-Kotlin Base64 (java.util.Base64 needs API 26; minSdk is 24). Decodes std + URL-safe alphabets. */
object B64 {
    private const val STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun decode(input: String): ByteArray? {
        val s = input.trim().trimEnd('=').replace('-', '+').replace('_', '/')
        var buf = 0; var bits = 0
        val out = ByteArrayOutputStream()
        for (ch in s) {
            if (ch == '\n' || ch == '\r' || ch == ' ') continue
            val v = STD.indexOf(ch)
            if (v < 0) return null
            buf = ((buf shl 6) or v) and 0xFFFF
            bits += 6
            if (bits >= 8) { bits -= 8; out.write((buf shr bits) and 0xFF) }
        }
        return out.toByteArray()
    }

    fun decodeString(input: String): String? = decode(input)?.toString(Charsets.UTF_8)

    fun encode(data: ByteArray, urlSafe: Boolean = false, pad: Boolean = true): String {
        val alpha = if (urlSafe) STD.replace('+', '-').replace('/', '_') else STD
        val sb = StringBuilder()
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else -1
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else -1
            sb.append(alpha[b0 shr 2])
            sb.append(alpha[((b0 and 3) shl 4) or (if (b1 < 0) 0 else b1 shr 4)])
            if (b1 >= 0) sb.append(alpha[((b1 and 15) shl 2) or (if (b2 < 0) 0 else b2 shr 6)]) else if (pad) sb.append('=')
            if (b2 >= 0) sb.append(alpha[b2 and 63]) else if (pad) sb.append('=')
            i += 3
        }
        return sb.toString()
    }
}
