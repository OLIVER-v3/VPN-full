package com.zyro.vpn

import com.zyro.vpn.config.*
import com.zyro.vpn.engine.SingboxConfigBuilder
import com.zyro.vpn.config.ConfigExporter
import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    private val id = "11111111-2222-3333-4444-555555555555"

    @Test fun vlessReality() {
        val c = ConfigParser.parse("vless://$id@example.com:443?type=tcp&security=reality&pbk=KEY&sid=ab&sni=x.com&flow=xtls-rprx-vision#N")
        assertEquals(Protocol.VLESS, c.protocol); assertTrue(c.reality); assertEquals("N", c.name)
        assertTrue(SingboxConfigBuilder.build(c).contains("\"reality\""))
    }
    @Test fun vmessWs() {
        val j = """{"ps":"a","add":"h.com","port":"443","id":"$id","aid":"0","net":"ws","path":"/p","host":"h.com","tls":"tls"}"""
        val c = ConfigParser.parse("vmess://" + java.util.Base64.getEncoder().encodeToString(j.toByteArray()))
        assertEquals("ws", c.network); assertTrue(c.tls)
    }
    @Test fun ssBothForms() {
        val b = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("aes-256-gcm:pw".toByteArray())
        assertEquals("pw", ConfigParser.parse("ss://$b@1.2.3.4:8388#x").password)
    }
    @Test fun invalidPortRejected() {
        try { ConfigParser.parse("trojan://pw@h.com:99999"); fail() } catch (_: ConfigException) {}
    }
}

class RoundTripTest {
    private val id = "11111111-2222-3333-4444-555555555555"
    @Test fun exportThenParse() {
        val src = listOf(
            "vless://$id@example.com:443?type=ws&security=tls&sni=a.com&path=%2Fws&host=a.com#One",
            "trojan://pw@example.com:443?sni=a.com#Two",
            "socks5://u:p@1.2.3.4:1080#Three",
        )
        for (s in src) {
            val c = ConfigParser.parse(s)
            val again = ConfigParser.parse(ConfigExporter.toUri(c))
            assertEquals(c.protocol, again.protocol); assertEquals(c.host, again.host)
            assertEquals(c.port, again.port); assertEquals(c.network, again.network)
        }
    }
    @Test fun b64RoundTrip() {
        val d = "hello:wörld?/>".toByteArray()
        assertArrayEquals(d, com.zyro.vpn.utils.B64.decode(com.zyro.vpn.utils.B64.encode(d)))
        assertArrayEquals(d, com.zyro.vpn.utils.B64.decode(com.zyro.vpn.utils.B64.encode(d, true, false)))
    }
}
