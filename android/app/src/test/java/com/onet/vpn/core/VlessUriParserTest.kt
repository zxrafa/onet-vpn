package com.onet.vpn.core

import com.onet.vpn.model.VpnProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VlessUriParserTest {

    @Test
    fun parsesVlessWsTlsLink() {
        val uri = "vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@vpn.acquacloud.com:443" +
            "?encryption=none&security=tls&type=ws&path=%2Fws&sni=vpn.acquacloud.com&fp=chrome&allowInsecure=1#ONet-TLS-443"

        val result = VlessUriParser.parse(uri)
        assertTrue(result.isSuccess)
        val profile = result.getOrThrow()
        assertEquals("ONet-TLS-443", profile.name)
        assertEquals("vpn.acquacloud.com", profile.serverAddress)
        assertEquals(443, profile.port)
        assertEquals("4ad08bb6-4f7a-4553-a085-a91b19e63a25", profile.uuid)
        assertEquals("/ws", profile.wsPath)
        assertEquals("vpn.acquacloud.com", profile.sni)
        assertTrue(profile.tlsEnabled)
        assertTrue(profile.allowInsecure)
        assertEquals(VpnProfile.DEFAULT_MTU, profile.mtu)
        assertEquals("1.1.1.1", profile.primaryDns)
        assertEquals("8.8.8.8", profile.secondaryDns)
        assertTrue(profile.dualStackIpv6)
    }

    @Test
    fun parsesVlessWsPlainTestLink() {
        val uri = "vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@198.51.100.10:10080" +
            "?encryption=none&security=none&type=ws&path=%2Fws#ONet-Test-10080"

        val profile = VlessUriParser.parse(uri).getOrThrow()
        assertEquals("198.51.100.10", profile.serverAddress)
        assertEquals(10080, profile.port)
        assertFalse(profile.tlsEnabled)
        assertEquals("/ws", profile.wsPath)
    }

    @Test
    fun supportsIpv6HostAndRoundTrip() {
        val uri = "vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@[2001:db8::1]:443" +
            "?encryption=none&security=tls&type=ws&path=%2Fonet&sni=example.com#IPv6"

        val parsed = VlessUriParser.parse(uri).getOrThrow()
        assertEquals("2001:db8::1", parsed.serverAddress)
        val serialized = VlessUriParser.toUri(parsed)
        val reparsed = VlessUriParser.parse(serialized).getOrThrow()
        assertEquals(parsed.serverAddress, reparsed.serverAddress)
        assertEquals(parsed.port, reparsed.port)
        assertEquals(parsed.uuid, reparsed.uuid)
        assertEquals(parsed.wsPath, reparsed.wsPath)
    }

    @Test
    fun rejectsInvalidUuidAndScheme() {
        val badScheme = VlessUriParser.validate("vmess://not-vless")
        assertFalse(badScheme.isValid)

        val badUuid = VlessUriParser.validate("vless://invalid-uuid@example.com:443?type=ws&security=tls")
        assertFalse(badUuid.isValid)

        val badPort = VlessUriParser.validate("vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@example.com:70000?type=ws")
        assertFalse(badPort.isValid)
    }

    @Test
    fun parsesAndSerializesXhttpLink() {
        val uri = "vless://4ad08bb6-4f7a-4553-a085-a91b19e63a25@onet-vpn.acq.lat:443" +
            "?encryption=none&security=tls&type=xhttp&path=%2Fxhttp&sni=onet-vpn.acq.lat&host=onet-vpn.acq.lat&fp=ios#ONet-XHTTP"

        val parsed = VlessUriParser.parse(uri).getOrThrow()
        assertEquals("xhttp", parsed.transport)
        assertEquals("/xhttp", parsed.wsPath)
        assertEquals("onet-vpn.acq.lat", parsed.wsHost)
        assertEquals("ios", parsed.fingerprint)

        val serialized = VlessUriParser.toUri(parsed)
        assertTrue(serialized.contains("type=xhttp"))
        assertTrue(serialized.contains("path=%2Fxhttp"))
        assertTrue(serialized.contains("host=onet-vpn.acq.lat"))
    }
}
