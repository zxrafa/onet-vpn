package com.onet.vpn.core

import com.onet.vpn.model.VpnProfile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class XrayConfigBuilderTest {

    @Test
    fun derivesValid32ByteBase64UrlXudpBaseKey() {
        val key = XrayConfigBuilder.deriveXudpBaseKey("a1b2c3d4e5f60718")
        assertFalse(key.contains("="))
        assertFalse(key.contains("\n"))
        assertFalse(key.contains("+"))
        assertFalse(key.contains("/"))
        val decoded = Base64.getUrlDecoder().decode(key)
        assertEquals(32, decoded.size)

        val fallback = XrayConfigBuilder.deriveXudpBaseKey("")
        assertEquals(32, Base64.getUrlDecoder().decode(fallback).size)
    }

    @Test
    fun buildsDualStackTunVlessWsTlsConfig() {
        val profile = VpnProfile(
            name = "AcquaCloud TLS",
            serverAddress = "vpn.acquacloud.com",
            port = 443,
            uuid = "4ad08bb6-4f7a-4553-a085-a91b19e63a25",
            wsPath = "/ws",
            sni = "vpn.acquacloud.com",
            tlsEnabled = true,
            pinnedPeerCertSha256 = "abc123def456",
            mtu = 1400,
            primaryDns = "1.1.1.1",
            secondaryDns = "8.8.8.8",
            dualStackIpv6 = true
        )

        val json = JSONObject(
            XrayConfigBuilder.buildClientConfig(
                profile = profile,
                includeTunInbound = true,
                resolvedServerIps = listOf("104.21.10.20", "172.67.30.40")
            )
        )

        val dns = json.getJSONObject("dns")
        assertEquals("dns-out", dns.getString("tag"))
        assertEquals("UseIP", dns.getString("queryStrategy"))
        val dnsServers = dns.getJSONArray("servers")
        assertEquals("dns-direct", dnsServers.getJSONObject(0).getString("tag"))
        assertEquals("full:vpn.acquacloud.com", dnsServers.getJSONObject(0).getJSONArray("domains").getString(0))
        assertEquals("1.1.1.1", dnsServers.getString(1))
        assertEquals("8.8.8.8", dnsServers.getString(2))
        assertEquals("2606:4700:4700::1111", dnsServers.getString(3))
        val hosts = dns.getJSONObject("hosts").getJSONArray("vpn.acquacloud.com")
        assertEquals("104.21.10.20", hosts.getString(0))
        assertEquals("172.67.30.40", hosts.getString(1))

        val inbounds = json.getJSONArray("inbounds")
        val tun = inbounds.getJSONObject(0)
        assertEquals("tun", tun.getString("protocol"))
        assertEquals(1400, tun.getJSONObject("settings").getInt("MTU"))
        assertEquals("tun0", tun.getJSONObject("settings").getString("name"))

        val proxy = json.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("vless", proxy.getString("protocol"))
        val vnext = proxy.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0)
        assertEquals("vpn.acquacloud.com", vnext.getString("address"))
        assertEquals(443, vnext.getInt("port"))
        assertEquals(
            "4ad08bb6-4f7a-4553-a085-a91b19e63a25",
            vnext.getJSONArray("users").getJSONObject(0).getString("id")
        )

        val stream = proxy.getJSONObject("streamSettings")
        assertEquals("ws", stream.getString("network"))
        assertEquals("tls", stream.getString("security"))
        assertEquals("UseIP", stream.getJSONObject("sockopt").getString("domainStrategy"))
        assertEquals("/ws", stream.getJSONObject("wsSettings").getString("path"))
        assertEquals("vpn.acquacloud.com", stream.getJSONObject("wsSettings").getString("host"))
        val tlsSettings = stream.getJSONObject("tlsSettings")
        assertTrue(!tlsSettings.has("allowInsecure"))
        assertEquals("abc123def456", tlsSettings.getString("pinnedPeerCertSha256"))

        val rules = json.getJSONObject("routing").getJSONArray("rules")
        assertEquals("dns-direct", rules.getJSONObject(0).getJSONArray("inboundTag").getString(0))
        assertEquals("direct", rules.getJSONObject(0).getString("outboundTag"))
        assertEquals("dns-out", rules.getJSONObject(1).getJSONArray("inboundTag").getString(0))
        assertEquals("proxy", rules.getJSONObject(1).getString("outboundTag"))
    }
}
