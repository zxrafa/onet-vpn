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
    fun buildsDualStackTunVlessWsTlsConfigWithDnsHijackAndEarlyData() {
        val profile = VpnProfile(
            name = "AcquaCloud WS",
            serverAddress = "onet-vpn.acq.lat",
            port = 443,
            uuid = "4ad08bb6-4f7a-4553-a085-a91b19e63a25",
            wsPath = "/ws",
            sni = "onet-vpn.acq.lat",
            tlsEnabled = true,
            pinnedPeerCertSha256 = "abc123def456",
            fingerprint = "ios",
            transport = "ws",
            mtu = 1400,
            primaryDns = "1.1.1.1",
            secondaryDns = "8.8.8.8",
            dualStackIpv6 = true
        )

        val json = JSONObject(
            XrayConfigBuilder.buildClientConfig(
                profile = profile,
                includeTunInbound = true,
                resolvedServerIps = listOf("104.21.9.185", "172.67.143.104"),
                errorLogPath = "/data/user/0/com.onet.vpn/files/xray-error.log"
            )
        )

        assertEquals("/data/user/0/com.onet.vpn/files/xray-error.log", json.getJSONObject("log").getString("error"))

        val dns = json.getJSONObject("dns")
        assertEquals("dns-module", dns.getString("tag"))
        assertEquals("UseIP", dns.getString("queryStrategy"))
        val dnsServers = dns.getJSONArray("servers")
        assertEquals("dns-direct", dnsServers.getJSONObject(0).getString("tag"))
        assertEquals("full:onet-vpn.acq.lat", dnsServers.getJSONObject(0).getJSONArray("domains").getString(0))
        assertEquals("dns-direct-v6", dnsServers.getJSONObject(1).getString("tag"))
        assertEquals("https://1.1.1.1/dns-query", dnsServers.getString(2))
        assertEquals("1.1.1.1", dnsServers.getString(3))
        assertEquals("8.8.8.8", dnsServers.getString(4))
        val hosts = dns.getJSONObject("hosts")
        assertEquals("104.21.9.185", hosts.getJSONArray("onet-vpn.acq.lat").getString(0))
        assertTrue(hosts.has("one.one.one.one"))
        assertTrue(hosts.has("dns.google"))

        val inbounds = json.getJSONArray("inbounds")
        val tun = inbounds.getJSONObject(0)
        assertEquals("tun", tun.getString("protocol"))
        assertEquals(1400, tun.getJSONObject("settings").getInt("MTU"))
        assertEquals("xray0", tun.getJSONObject("settings").getString("name"))
        assertTrue(tun.getJSONObject("sniffing").getBoolean("routeOnly"))

        val outbounds = json.getJSONArray("outbounds")
        val proxy = outbounds.getJSONObject(0)
        assertEquals("vless", proxy.getString("protocol"))
        val stream = proxy.getJSONObject("streamSettings")
        assertEquals("ws", stream.getString("network"))
        assertEquals("tls", stream.getString("security"))
        val sockopt = stream.getJSONObject("sockopt")
        assertEquals("UseIP", sockopt.getString("domainStrategy"))
        assertTrue(sockopt.getBoolean("tcpNoDelay"))
        assertEquals(1, sockopt.getJSONObject("happyEyeballs").getInt("interleave"))
        assertEquals("/ws?ed=2048", stream.getJSONObject("wsSettings").getString("path"))
        assertEquals("onet-vpn.acq.lat", stream.getJSONObject("wsSettings").getString("host"))
        val tlsSettings = stream.getJSONObject("tlsSettings")
        assertFalse(tlsSettings.has("allowInsecure"))
        assertEquals("abc123def456", tlsSettings.getString("pinnedPeerCertSha256"))
        assertEquals("ios", tlsSettings.getString("fingerprint"))

        val dnsOutbound = outbounds.getJSONObject(3)
        assertEquals("dns", dnsOutbound.getString("protocol"))
        assertEquals("dns-out", dnsOutbound.getString("tag"))

        val rules = json.getJSONObject("routing").getJSONArray("rules")
        assertEquals("tun", rules.getJSONObject(0).getJSONArray("inboundTag").getString(0))
        assertEquals("53", rules.getJSONObject(0).getString("port"))
        assertEquals("dns-out", rules.getJSONObject(0).getString("outboundTag"))
        assertEquals("dns-direct", rules.getJSONObject(1).getJSONArray("inboundTag").getString(0))
        assertEquals("direct", rules.getJSONObject(1).getString("outboundTag"))
        assertEquals("dns-module", rules.getJSONObject(2).getJSONArray("inboundTag").getString(0))
        assertEquals("proxy", rules.getJSONObject(2).getString("outboundTag"))
    }

    @Test
    fun buildsXhttpH2TurboConfig() {
        val profile = VpnProfile(
            name = "AcquaCloud XHTTP H2",
            serverAddress = "onet-vpn.acq.lat",
            port = 443,
            uuid = "4ad08bb6-4f7a-4553-a085-a91b19e63a25",
            wsPath = "/xhttp",
            wsHost = "onet-vpn.acq.lat",
            sni = "onet-vpn.acq.lat",
            tlsEnabled = true,
            fingerprint = "ios",
            transport = "xhttp",
            mtu = 1400
        )

        val json = JSONObject(
            XrayConfigBuilder.buildClientConfig(
                profile = profile,
                includeTunInbound = true,
                resolvedServerIps = listOf("172.67.143.104")
            )
        )

        val proxy = json.getJSONArray("outbounds").getJSONObject(0)
        assertFalse(proxy.has("mux"))
        val stream = proxy.getJSONObject("streamSettings")
        assertEquals("xhttp", stream.getString("network"))
        val xhttp = stream.getJSONObject("xhttpSettings")
        assertEquals("/xhttp", xhttp.getString("path"))
        assertEquals("onet-vpn.acq.lat", xhttp.getString("host"))
        assertEquals("auto", xhttp.getString("mode"))
        val alpn = stream.getJSONObject("tlsSettings").getJSONArray("alpn")
        assertEquals("h2", alpn.getString(0))
        assertEquals("http/1.1", alpn.getString(1))
    }
}
